package com.milan.b01.widget

import com.milan.b01.data.ChargeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 小组件文案的防回归：按钮只写“下一步动作”，状态只写“当前怎么样”。
 *
 * 0.3.39 的 bug 就是两者混在一起：未上锁时按钮显示“上锁”，用户以为点完会变成上锁。
 */
class ControlWidgetCopyTest {

    @Test
    fun `unlocked shows lock action not lock status`() {
        assertEquals("锁车", ControlWidgetCopy.lockActionLabel(false))
        assertEquals("上锁", ControlWidgetCopy.lockCommandLabel(false))
        assertEquals("未上锁", ControlWidgetCopy.statusText(locked = false))
    }

    @Test
    fun `locked shows unlock action and locked status`() {
        assertEquals("解锁", ControlWidgetCopy.lockActionLabel(true))
        assertEquals("已上锁", ControlWidgetCopy.statusText(locked = true))
    }

    @Test
    fun `unknown lock disables action`() {
        assertEquals("门锁未知", ControlWidgetCopy.lockActionLabel(null))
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
    fun `trunk action follows current trunk state`() {
        assertEquals("关后备箱", ControlWidgetCopy.trunkActionLabel(true))
        assertEquals("关后备箱", ControlWidgetCopy.trunkCommandLabel(true))
        assertEquals("开后备箱", ControlWidgetCopy.trunkActionLabel(false))
        assertEquals("开后备箱", ControlWidgetCopy.trunkCommandLabel(false))
        assertEquals("后备箱未知", ControlWidgetCopy.trunkActionLabel(null))
        assertNull(ControlWidgetCopy.trunkCommandLabel(null))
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
