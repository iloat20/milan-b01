package com.milan.b01.protocol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 指令语义的回归：瞬时动作与锁存动作必须区分。
 *
 * 这不是文案测试，而是状态机的前提：只有 `momentary = true` 的指令允许跳过
 * “待车辆确认”窗口；如果鸣笛被误标成 false，它会把所有控车按钮锁死 10 分钟。
 */
class ControlCommandsTest {

    @Test
    fun `horn and charge-gun unlock are momentary`() {
        assertTrue(ControlCommands.byLabel("鸣笛寻车")!!.momentary)
        assertTrue(ControlCommands.byLabel("解锁充电枪")!!.momentary)
    }

    @Test
    fun `latching actions stay confirmable`() {
        assertFalse(ControlCommands.byLabel("上锁")!!.momentary)
        assertFalse(ControlCommands.byLabel("开空调")!!.momentary)
        assertFalse(ControlCommands.byLabel("开后备箱")!!.momentary)
    }
}
