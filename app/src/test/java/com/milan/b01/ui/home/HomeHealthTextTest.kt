package com.milan.b01.ui.home

import com.milan.b01.data.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新卡的纯文案/边界测试：开合三态、前舱双别名、胎压计数、包电压门槛和充电功率。
 * 这里不渲染 Compose，只锁住"没有数据时不能编一个正常值"的规则。
 */
class HomeHealthTextTest {

    private fun status(
        signals: Map<String, String> = emptyMap(),
        chargeState: Int? = null,
        tyres: List<Double?> = emptyList(),
    ) = VehicleStatus(
        vin = "TESTVIN0000000002",
        capturedAtMs = 1L,
        soc = 62.0,
        rangeKm = 380.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = true,
        chargeState = chargeState,
        chargeRemainMinutes = null,
        speedKmh = null,
        tyrePressures = tyres,
        latitude = null,
        longitude = null,
        signals = signals,
    )

    @Test
    fun `四门全关才算关闭，任一门未知就保持未知`() {
        val allClosed = mapOf(
            "lbcmDriverDoorStatus" to "0",
            "rbcmDriverDoorStatus" to "0",
            "lbcmLeftRearDoorStatus" to "0",
            "rbcmRightRearDoorStatus" to "0",
        )
        assertEquals(false, doorsOpen(status(allClosed)))
        assertEquals(true, doorsOpen(status(allClosed + ("rbcmRightRearDoorStatus" to "1"))))
        assertNull(doorsOpen(status(allClosed - "rbcmRightRearDoorStatus")))
    }

    @Test
    fun `前舱两个别名任一明确关闭即可报关闭`() {
        assertEquals(false, hoodOpen(status(mapOf("hoodStatus" to "0"))))
        assertEquals(false, hoodOpen(status(mapOf("fbcmHoodStatus" to "closed"))))
        assertEquals(true, hoodOpen(status(mapOf("hoodStatus" to "0", "fbcmHoodStatus" to "1"))))
        assertNull(hoodOpen(status()))
    }

    @Test
    fun `四类开合全部明确关闭才允许收起状态卡`() {
        val allClosed = mapOf(
            "lbcmDriverDoorStatus" to "0",
            "rbcmDriverDoorStatus" to "0",
            "lbcmLeftRearDoorStatus" to "0",
            "rbcmRightRearDoorStatus" to "0",
            "driverWindowStatus" to "0",
            "rightFrontWindowStatus" to "0",
            "leftRearWindowStatus" to "0",
            "rightRearWindowStatus" to "0",
            "bbcmBackDoorStatus" to "0",
            "hoodStatus" to "0",
        )
        assertTrue(bodyAllClosed(status(allClosed)))
        // 任一舱门/车窗未知或打开，都必须保留状态卡让用户看到哪一项不可确认。
        assertFalse(bodyAllClosed(status(allClosed - "hoodStatus")))
        assertFalse(bodyAllClosed(status(allClosed - "rightRearWindowStatus")))
        assertFalse(bodyAllClosed(status(allClosed + ("driverWindowStatus" to "1"))))
    }

    @Test
    fun `只有车速为零且 P 挡才算驻车`() {
        val parked = status().copy(speedKmh = 0.0)
        assertTrue(isParked(parked))
        assertFalse(isParked(parked.copy(speedKmh = 5.0)))
        assertFalse(isParked(parked.copy(gear = "D")))
        assertFalse(isParked(status()))
    }

    @Test
    fun `总里程带千位分隔`() {
        assertEquals("12,000 km", odometerText(status()))
        assertEquals("--", odometerText(status().copy(odometerKm = null)))
    }

    @Test
    fun `自充电后里程缺失保持占位符`() {
        assertEquals("自充电后 128 km", sinceChargeText(128.0))
        assertEquals("自充电后 12.5 km", sinceChargeText(12.5))
        assertEquals("自充电后 --", sinceChargeText(null))
        assertEquals("自充电后 --", sinceChargeText(Double.NaN))
        assertEquals("自充电后 --", sinceChargeText(-1.0))
    }

    @Test
    fun `胎压只报已上报数量，不推断正常`() {
        assertEquals("4/4 已上报", tyreHealthSummary(status(tyres = listOf(2.5, 2.6, 2.7, 2.5))))
        assertEquals("2/4 已上报", tyreHealthSummary(status(tyres = listOf(2.5, 2.6, null, null))))
        assertEquals("暂无数据", tyreHealthSummary(status(tyres = listOf(null, null, null, null))))
    }

    @Test
    fun `包电压低于五十伏按缺失处理`() {
        assertEquals(402.0, packVoltage(status(mapOf("batteryVoltage" to "402")))!!, 0.001)
        assertNull(packVoltage(status(mapOf("batteryVoltage" to "12.4"))))
        assertNull(packVoltage(status()))
        assertEquals(398.0, packVoltage(status(mapOf("packVoltage" to "398")))!!, 0.001)
    }

    @Test
    fun `只有充电中才算充电功率`() {
        val charging = status(
            signals = mapOf("batteryVoltage" to "402", "batteryCurrent" to "-18"),
            chargeState = 1,
        )
        assertEquals(7.236, chargePowerKw(charging)!!, 0.001)
        assertNull(chargePowerKw(charging.copy(chargeState = 0)))
        assertNull(chargePowerKw(charging.copy(signals = mapOf("batteryVoltage" to "402"))))
    }

    @Test
    fun `电池指标缺项显示占位符`() {
        val full = status(
            signals = mapOf(
                "batteryVoltage" to "402",
                "batteryCurrent" to "18",
                "minBatteryTemp" to "28",
            ),
            chargeState = 1,
        )
        assertEquals("402 V", batteryVoltageText(full))
        assertEquals("28 °C", batteryTempText(full))
        assertEquals("7.2 kW", chargePowerText(full))

        val empty = status()
        assertEquals("--", batteryVoltageText(empty))
        assertEquals("--", batteryTempText(empty))
        assertEquals("--", chargePowerText(empty))
    }
}
