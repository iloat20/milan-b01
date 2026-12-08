package com.milan.b01.ui.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 布局级验证：让真实的 Grid 去测量，再读每个动作的实际位置，而不是断言某个函数返回 4。
 *
 * 注意 `contentDescription` 挂在 `QuickAction` 内部 64dp 的点击区上，不是格子本身；
 * 该点击区在满宽格子里水平居中，所以"相邻图标左边缘的间距 = 列宽 + 间距"，
 * 用它就能反推列宽与间距，同时"不同 top 值的个数"就是行数。
 *
 * 容器宽度取 HomeScreen 实际给到的手上宽度：360dp 屏左右各 20dp 页边距 → 320dp；
 * 700dp 屏左右各 28dp → 644dp。qualifiers 用 mdpi，dp 与 px 一一对应，没有取整偏差。
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class QuickControlsLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val iconSizeDp = 64f
    private val gapDp = 8f

    private val status = VehicleStatus(
        vin = "TESTVIN0000000000",
        capturedAtMs = 0L,
        soc = 62.0,
        rangeKm = 380.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = true,
        chargeState = 0,
        chargeRemainMinutes = null,
        speedKmh = null,
        tyrePressures = emptyList(),
        latitude = null,
        longitude = null,
        // 布局测试要有明确的空调/后备箱状态，否则三态逻辑会如实显示“状态未知”，
        // 四格就不是“解锁/空调/后备箱/寻车”这四个可操作动作了。
        signals = mapOf("acSwitch" to "0", "bbcmBackDoorStatus" to "0"),
    )

    private val descriptions = listOf(
        "解锁，已上锁",
        "空调，已关闭",
        "后备箱，已关闭",
        "寻车，鸣笛",
    )

    private fun setContent(widthDp: Int) {
        compose.setContent {
            Box(Modifier.requiredWidth(widthDp.dp).fillMaxWidth()) {
                QuickControls(status = status, gate = ControlGate.Open, onControl = {})
            }
        }
    }

    /** 每个动作图标的 (左, 上) 位置，按插入顺序。 */
    private fun iconOrigins(): List<Pair<Float, Float>> = descriptions.map { desc ->
        val rect = compose.onNodeWithContentDescription(desc).getBoundsInRoot()
        rect.left.value to rect.top.value
    }

    @Test
    fun `360dp 手机宽度排成一行四项`() {
        setContent(widthDp = 320)

        val icons = iconOrigins()
        assertEquals("行数", 1, icons.map { it.second }.distinct().size)
        icons.drop(1).forEach { assertEquals("同一行", icons[0].second, it.second, 0.5f) }

        // 列宽 = (320 - 3*8) / 4 = 74dp，图标间距 = 74 + 8 = 82dp
        val pitches = icons.zipWithNext { a, b -> b.first - a.first }
        pitches.forEach { assertEquals("列距", 82f, it, 1.0f) }
        assertEquals("四列等宽", pitches.first(), pitches.last(), 1.0f)

        // 首列图标左边 = (74 - 64) / 2 = 5dp：证明格子是满宽、图标居中
        val cellWidth = pitches.first() - gapDp
        assertEquals("首列留白", (cellWidth - iconSizeDp) / 2f, icons[0].first, 1.0f)
    }

    @Test
    @Config(qualifiers = "w700dp-h900dp-mdpi")
    fun `700dp 折叠屏或平板宽度排成四列一行`() {
        setContent(widthDp = 644)

        val icons = iconOrigins()
        assertEquals("行数", 1, icons.map { it.second }.distinct().size)
        icons.drop(1).forEach { assertEquals("同一行", icons[0].second, it.second, 0.5f) }

        // 列宽 = (644 - 3*8) / 4 = 155dp，图标间距 = 155 + 8 = 163dp
        val pitches = icons.zipWithNext { a, b -> b.first - a.first }
        pitches.forEach { assertEquals("列距", 163f, it, 1.0f) }
        assertEquals("四列等宽", pitches.first(), pitches.last(), 1.0f)

        val cellWidth = pitches.first() - gapDp
        assertEquals("首列留白", (cellWidth - iconSizeDp) / 2f, icons[0].first, 1.0f)
    }

    @Test
    fun `窄容器下单格仍容得下图标`() {
        setContent(widthDp = 280)
        val icons = iconOrigins()
        assertEquals("行数", 1, icons.map { it.second }.distinct().size)
        val cellWidth = (icons[1].first - icons[0].first) - gapDp
        // 280dp 容器是判据下限：4*64 + 3*8 = 280，刚好不退回 2×2
        assertTrue("格宽 ${cellWidth}dp 应 >= 64dp", cellWidth >= 64f)
    }
}
