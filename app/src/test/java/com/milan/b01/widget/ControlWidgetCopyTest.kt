package com.milan.b01.widget

import com.milan.b01.data.ChargeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 小组件文案的防回归：格子只写“车现在怎么样”，命令标签单独走 `*CommandLabel`。
 *
 * 0.3.39 的 bug 是两者混在一起（未上锁时格子写“上锁”，用户以为点完会变成上锁）；
 * 0.4.13 起图标也改成车况语义，文字与图标必须同时说车况，不能一个说状态一个说动作。
 */
class ControlWidgetCopyTest {

    @Test
    fun `unlocked shows unlocked state text and lock command`() {
        // 0.4.13 起按钮文字画车况；动作只在点击时发出去，不再写在格子里。
        assertEquals("未上锁", ControlWidgetCopy.lockStateLabel(false))
        assertEquals("上锁", ControlWidgetCopy.lockCommandLabel(false))
        assertEquals("未上锁", ControlWidgetCopy.statusText(locked = false))
    }

    @Test
    fun `locked shows locked state text and unlock command`() {
        assertEquals("已上锁", ControlWidgetCopy.lockStateLabel(true))
        assertEquals("解锁", ControlWidgetCopy.lockCommandLabel(true))
        assertEquals("已上锁", ControlWidgetCopy.statusText(locked = true))
    }

    @Test
    fun `unknown lock disables action`() {
        assertEquals("门锁未知", ControlWidgetCopy.lockStateLabel(null))
        assertNull(ControlWidgetCopy.lockCommandLabel(null))
        assertEquals("未同步", ControlWidgetCopy.statusText())
    }

    @Test
    fun `pending and unconfirmed win over lock state`() {
        // 缺时间戳时按第一档“正在下发”，不拿 now−0 误判成超时。
        assertEquals("解锁 正在下发", ControlWidgetCopy.statusText(pending = "解锁", locked = true))
        assertEquals("解锁 未确认", ControlWidgetCopy.statusText(unconfirmed = "解锁", locked = false))
    }

    @Test
    fun `pending status follows wait windows`() {
        val now = 1_000_000L
        assertEquals("解锁 正在下发", ControlWidgetCopy.statusText(pending = "解锁", startedAtMs = now - 2_900L, nowMs = now))
        assertEquals("解锁 正在唤醒车辆", ControlWidgetCopy.statusText(pending = "解锁", startedAtMs = now - 3_000L, nowMs = now))
        assertEquals("解锁 正在唤醒车辆", ControlWidgetCopy.statusText(pending = "解锁", startedAtMs = now - 29_900L, nowMs = now))
        assertEquals("解锁 已下发，等待车辆确认", ControlWidgetCopy.statusText(pending = "解锁", startedAtMs = now - 30_000L, nowMs = now))
        assertEquals("解锁 已下发，等待车辆确认", ControlWidgetCopy.statusText(pending = "解锁", startedAtMs = now - 89_900L, nowMs = now))
        assertEquals("解锁 未确认，可能已执行", ControlWidgetCopy.statusText(pending = "解锁", startedAtMs = now - 90_100L, nowMs = now))
    }

    @Test
    fun `charging and completed have their own status`() {
        assertEquals("充电中", ControlWidgetCopy.statusText(charging = true))
        assertEquals("已充满", ControlWidgetCopy.statusText(chargeState = ChargeState.COMPLETED))
    }

    @Test
    fun `trunk text follows current trunk state`() {
        assertEquals("后备箱开", ControlWidgetCopy.trunkStateLabel(true))
        assertEquals("关后备箱", ControlWidgetCopy.trunkCommandLabel(true))
        assertEquals("后备箱关", ControlWidgetCopy.trunkStateLabel(false))
        assertEquals("开后备箱", ControlWidgetCopy.trunkCommandLabel(false))
        assertEquals("后备箱未知", ControlWidgetCopy.trunkStateLabel(null))
        assertNull(ControlWidgetCopy.trunkCommandLabel(null))
    }

    @Test
    fun `climate text follows ac state`() {
        assertEquals("空调开", ControlWidgetCopy.climateStateLabel(true))
        assertEquals("空调关", ControlWidgetCopy.climateStateLabel(false))
        assertEquals("空调未知", ControlWidgetCopy.climateStateLabel(null))
    }

    @Test
    fun `vehicle detail shows known trunk and ac only`() {
        assertEquals("后备箱已关 · 空调关", ControlWidgetCopy.vehicleDetail(false, false))
        assertEquals("后备箱未关 · 空调开", ControlWidgetCopy.vehicleDetail(true, true))
        assertNull(ControlWidgetCopy.vehicleDetail(null, null))
        assertEquals("后备箱已关", ControlWidgetCopy.vehicleDetail(false, null))
    }

    @Test
    fun `long control message is shortened before the colon`() {
        assertEquals(
            "操作密码不正确",
            ControlWidgetCopy.statusText(message = "操作密码不正确，请重新输入后再试。"),
        )
    }

    @Test
    fun `widget font size stays at physical baseline when system font grows`() {
        // 1.0 原样；1.3/2.0 按比例缩小，物理字号不变；0.85 不反向放大。
        assertEquals(30f, widgetFontSize(30f, 1.0f), 0.001f)
        assertEquals(30f / 1.3f, widgetFontSize(30f, 1.3f), 0.001f)
        assertEquals(15f, widgetFontSize(30f, 2.0f), 0.001f)
        assertEquals(30f, widgetFontSize(30f, 0.85f), 0.001f)
    }
}
