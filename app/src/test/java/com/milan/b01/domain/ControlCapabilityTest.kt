package com.milan.b01.domain

import com.milan.b01.data.VehicleStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 能力门禁：信号在，入口才在。缺信号必须整行消失，而不是给个默认关。 */
class ControlCapabilityTest {

    @Test
    fun `sunshade needs a numeric roof opening`() {
        assertTrue(ControlCapability.sunshade(car(mapOf("roofOpening" to "0"))))
        assertTrue(ControlCapability.sunshade(car(mapOf("roofOpening" to "40"))))
        assertFalse(ControlCapability.sunshade(car(emptyMap())))
        assertFalse(ControlCapability.sunshade(car(mapOf("roofOpening" to "null"))))
    }

    @Test
    fun `battery preheat needs an integer thermal request`() {
        assertTrue(ControlCapability.batteryPreheat(car(mapOf("batteryThermalRequest" to "0"))))
        assertTrue(ControlCapability.batteryPreheat(car(mapOf("batteryThermalRequest" to "4"))))
        assertFalse(ControlCapability.batteryPreheat(car(emptyMap())))
        assertFalse(ControlCapability.batteryPreheat(car(mapOf("batteryThermalRequest" to "ptcon"))))
    }

    @Test
    fun `sunroof signal alone does not unlock the sunshade row`() {
        // 1718 sunroofOpening 是天窗，不是遮阳帘：C11 那类车型的信号不能替 B01 开门。
        assertFalse(ControlCapability.sunshade(car(mapOf("sunroofOpening" to "50"))))
    }

    private fun car(signals: Map<String, String>) = VehicleStatus(
        vin = "VIN-TEST",
        capturedAtMs = 2_000L,
        soc = 55.0,
        rangeKm = 300.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = true,
        chargeState = 0,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = listOf(null, null, null, null),
        latitude = null,
        longitude = null,
        signals = signals,
    )
}
