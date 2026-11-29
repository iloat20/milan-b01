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
        assertEquals("解锁 中…", ControlWidgetCopy.statusText(pending = "解锁", locked = true))
        assertEquals("解锁 待确认", ControlWidgetCopy.statusText(unconfirmed = "解锁", locked = false))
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
}
