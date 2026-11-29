package com.milan.b01.protocol

import org.junit.Assert.assertEquals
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

    @Test
    fun `window command offers close vent and half open but no full open`() {
        val close = ControlCommands.byLabel("车窗全关")!!
        val vent = ControlCommands.byLabel("车窗通风")!!
        val half = ControlCommands.byLabel("车窗半开")!!

        assertEquals(listOf("230", "230", "230"), listOf(close.id, vent.id, half.id))
        // 接口目录只有 0/2/5：0 全关、2 留缝微开、5 四窗各降 50%。没有“全开”值。
        assertEquals(
            listOf("""{"value":"0"}""", """{"value":"2"}""", """{"value":"5"}"""),
            listOf(close.state, vent.state, half.state),
        )
        assertFalse(listOf(close, vent, half).any { it.momentary })
    }
}
