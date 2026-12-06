package com.milan.b01.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 回归：控车前台通知 id 不能走进车况提醒的 id 区间。
 *
 * 旧实现是 `4100 + counter.incrementAndGet()`，无上限自增——进程内第 1100 次启动就会
 * 撞进提醒区间，`startForeground` 顶掉一条已发出的充电/低电量提醒，服务停止时再删掉它。
 *
 * 提醒侧的起点常量在 `VehicleAlertNotifier` 的 private companion 里，这里直接从源码读取，
 * 避免"测试里抄一份 5200、真实常量改了却没人发现"。
 */
class ControlRunNotificationIdsTest {

    private val alertSource = File("src/main/java/com/milan/b01/notify/VehicleAlertNotifier.kt")

    @Test
    fun `前台通知 id 永远落在自己的窗口内`() {
        repeat(5_000) {
            val id = ControlRunNotificationIds.next()
            assertTrue(
                "id=$id 越界，应在 ${ControlRunNotificationIds.BASE}..${ControlRunNotificationIds.BASE + ControlRunNotificationIds.WINDOW - 1}",
                id >= ControlRunNotificationIds.BASE &&
                    id < ControlRunNotificationIds.BASE + ControlRunNotificationIds.WINDOW,
            )
        }
    }

    @Test
    fun `前台通知 id 窗口不与车况提醒 id 区间重叠`() {
        val alertBase = requireNotNull(
            Regex("""const val BASE_ID = (\d+)""").find(alertSource.readText()),
        ) { "在 ${alertSource.path} 里找不到 BASE_ID 常量" }
            .groupValues[1]
            .toInt()
        val windowUpperExclusive = ControlRunNotificationIds.BASE + ControlRunNotificationIds.WINDOW
        assertTrue(
            "窗口上界 $windowUpperExclusive 侵入了提醒区间起点 $alertBase",
            windowUpperExclusive <= alertBase,
        )
    }

    @Test
    fun `循环复用而不是无限增长`() {
        val first = ControlRunNotificationIds.next()
        repeat(ControlRunNotificationIds.WINDOW - 1) { ControlRunNotificationIds.next() }
        // 转满一圈回到同一个槽位：证明是取模循环，不会把 id 推到提醒区间。
        assertTrue(
            "转一圈后应复用同一 id",
            ControlRunNotificationIds.next() == first,
        )
    }
}
