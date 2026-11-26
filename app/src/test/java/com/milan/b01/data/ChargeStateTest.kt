package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 充电状态缺失或遇到未知协议值时，不能冒充“未充电”。 */
class ChargeStateTest {

    @Test
    fun `missing charge state renders unknown`() {
        assertEquals("状态未知", ChargeState.label(null))
    }

    @Test
    fun `unknown protocol value renders unknown`() {
        assertEquals("状态未知", ChargeState.label(99))
    }

    @Test
    fun `known states keep their labels`() {
        assertEquals("未充电", ChargeState.label(ChargeState.IDLE))
        assertEquals("充电中", ChargeState.label(ChargeState.CHARGING))
        assertEquals("已充满", ChargeState.label(ChargeState.COMPLETED))
        assertEquals("充电故障", ChargeState.label(ChargeState.FAULT))
    }
}
