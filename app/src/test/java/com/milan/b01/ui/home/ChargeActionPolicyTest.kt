package com.milan.b01.ui.home

import com.milan.b01.data.ChargeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 充电按钮互斥规则：充电中只能停止，未充电只能开始，未知两个都禁。 */
class ChargeActionPolicyTest {

    @Test
    fun `unknown charge state disables both actions`() {
        val disabled = chargeDisabledLabels(null)
        assertTrue(disabled.contains("开始充电"))
        assertTrue(disabled.contains("停止充电"))
    }

    @Test
    fun `unrecognised charge enum disables both actions like null`() {
        // -1/未来新增枚举不能落进 else 分支被当成“未充电”，否则会放出“开始充电”。
        val disabled = chargeDisabledLabels(-1)
        assertTrue(disabled.contains("开始充电"))
        assertTrue(disabled.contains("停止充电"))
    }

    @Test
    fun `charging disables start but keeps stop available`() {
        val disabled = chargeDisabledLabels(ChargeState.CHARGING)
        assertTrue(disabled.contains("开始充电"))
        assertFalse(disabled.contains("停止充电"))
    }

    @Test
    fun `idle disables stop but keeps start available`() {
        val disabled = chargeDisabledLabels(ChargeState.IDLE)
        assertFalse(disabled.contains("开始充电"))
        assertTrue(disabled.contains("停止充电"))
    }

    @Test
    fun `completed disables stop but keeps start available`() {
        val disabled = chargeDisabledLabels(ChargeState.COMPLETED)
        assertFalse(disabled.contains("开始充电"))
        assertTrue(disabled.contains("停止充电"))
    }

    @Test
    fun `primary button always names the one action that is allowed`() {
        assertEquals("停止充电", chargePrimaryLabel(ChargeState.CHARGING))
        assertEquals("开始充电", chargePrimaryLabel(ChargeState.IDLE))
        assertEquals("开始充电", chargePrimaryLabel(ChargeState.COMPLETED))
        assertEquals("充电状态未知", chargePrimaryLabel(null))
        assertEquals("充电状态未知", chargePrimaryLabel(-1))
    }

    @Test
    fun `detail card only exists when the car is plugged or reports a charge state`() {
        assertFalse(shouldShowChargeDetail(null))
        assertFalse(shouldShowChargeDetail(ChargeState.IDLE))
        assertTrue(shouldShowChargeDetail(ChargeState.CHARGING))
        assertTrue(shouldShowChargeDetail(ChargeState.COMPLETED))
        assertTrue(shouldShowChargeDetail(ChargeState.FAULT))
        assertTrue(shouldShowChargeDetail(ChargeState.SCHEDULED))
        assertTrue(shouldShowChargeDetail(ChargeState.PAUSED))
    }
}
