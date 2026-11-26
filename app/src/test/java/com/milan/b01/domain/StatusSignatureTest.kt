package com.milan.b01.domain

import com.milan.b01.data.VehicleStatus
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 指纹漏字段会让新增展示项在节流窗口内静默停更。 */
class StatusSignatureTest {

    @Test
    fun `all displayed telemetry fields participate in signature`() {
        val base = car()
        listOf(
            base.copy(odometerKm = 12345.0),
            base.copy(speedKmh = 60.0),
            base.copy(insideTempC = 26.0),
            base.copy(chargeRemainMinutes = 42.0),
            base.copy(gear = "D"),
            base.copy(tyrePressures = listOf(2.6, 2.5, 2.4, 2.3)),
            base.copy(latitude = 25.1),
            base.copy(longitude = 114.9),
        ).forEach { changed ->
            assertNotEquals(StatusSignature.of(base, "我的 B01"), StatusSignature.of(changed, "我的 B01"))
        }
    }

    @Test
    fun `same values and different vin produce different signatures`() {
        val base = car()
        assertNotEquals(
            StatusSignature.of(base, "我的 B01"),
            StatusSignature.of(base.copy(vin = "VIN-B"), "我的 B01"),
        )
    }

    private fun car() = VehicleStatus(
        vin = "VIN-A",
        capturedAtMs = 1_000L,
        soc = 55.0,
        rangeKm = 350.0,
        odometerKm = 1200.0,
        insideTempC = 22.0,
        gear = "P",
        locked = true,
        chargeState = 0,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = listOf(2.5, 2.5, 2.4, 2.4),
        latitude = 25.0,
        longitude = 115.0,
        signals = mapOf("acSwitch" to "0", "doorOpen" to "0", "bbcmBackDoorStatus" to "0"),
    )
}
