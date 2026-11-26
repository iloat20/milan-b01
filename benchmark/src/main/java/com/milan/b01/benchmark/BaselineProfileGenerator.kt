package com.milan.b01.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 生成器：两条关键用户旅程。
 *
 * 1. [coldStartToHome] —— 冷启动 → 会话恢复 → 首页车况就绪。
 * 2. [homeToDataTrend] —— 首页 → 数据页 → 能耗趋势，并滚动一次让图表与列表进入 profile。
 *
 * 前提（必须写清楚，否则会被误读成"跑不起来是代码坏了"）：
 * - 采集要**真机/模拟器**，root 或 API 33+ 均可；没有设备时插件会直接报
 *   `No connected devices!`，所以本模块的采集任务只在你插上设备时才跑。
 * - 旅程 2 依赖**设备上已有登录会话**。生成器不注入账号密码（凭证不进仓库），
 *   所以插上设备前先手动登录一次；否则两次旅程都停在登录页，profile 只覆盖登录。
 * - 两条旅程各用一次 `collect`：插件会扫 `test-result.pb` 并把它们合并成一份 profile。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    /** 旅程一：冷启动到首页首屏可用。 */
    @Test
    fun coldStartToHome() = rule.collect(
        packageName = TARGET_PACKAGE,
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait()
        // 首帧之外再等一次 idle：首页的第一次车况刷新也在这一帧里，把它纳入 profile。
        device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE).depth(0)), TIMEOUT_MS)
        device.waitForIdle()
    }

    /** 旅程二：首页 → 数据页 → 能耗趋势（含一次列表滚动）。 */
    @Test
    fun homeToDataTrend() = rule.collect(
        packageName = TARGET_PACKAGE,
        includeInStartupProfile = false,
    ) {
        pressHome()
        startActivityAndWait()
        device.waitForIdle()

        // 底部标签栏：车辆 / 数据 / 我的。Compose 的文本会进 UiAutomator 的节点属性。
        device.findObject(By.text(TAB_DATA))?.click()
        device.wait(Until.hasObject(By.textContains(TREND_TITLE)), TIMEOUT_MS)
        device.waitForIdle()

        // 一次上滑：让「每日里程 / 充电记录」这些列表卡片真正被组合与绘制。
        val width = device.displayWidth
        val height = device.displayHeight
        device.swipe(width / 2, height * 3 / 4, width / 2, height / 4, SWIPE_STEPS)
        device.waitForIdle()
    }

    private companion object {
        const val TARGET_PACKAGE = "com.milan.b01"
        const val TAB_DATA = "数据"
        const val TREND_TITLE = "能耗趋势"
        const val TIMEOUT_MS = 5_000L
        const val SWIPE_STEPS = 20
    }
}
