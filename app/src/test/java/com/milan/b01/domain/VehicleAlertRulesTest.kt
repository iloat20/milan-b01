package com.milan.b01.domain

import com.milan.b01.data.AlertMemory
import com.milan.b01.data.ChargeState
import com.milan.b01.data.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleAlertRulesTest {

    @Test
    fun `charge start is edge triggered once`() {
        val first = evaluate(
            status = car(chargeState = ChargeState.CHARGING, soc = 32.0),
            memory = AlertMemory(lastChargeState = ChargeState.IDLE),
        )
        assertEquals(listOf(VehicleAlertKind.CHARGE_STARTED), first.alerts.map { it.kind })

        val same = VehicleAlertRules.evaluate(
            status = car(chargeState = ChargeState.CHARGING, soc = 33.0),
            preferences = AlertPreferences(),
            memory = first.memory,
        )
        assertTrue(same.alerts.isEmpty())
    }

    @Test
    fun `charge completion and fault are distinct edges`() {
        val completed = evaluate(
            status = car(chargeState = ChargeState.COMPLETED, soc = 100.0),
            memory = AlertMemory(lastChargeState = ChargeState.CHARGING),
        )
        assertEquals(listOf(VehicleAlertKind.CHARGE_COMPLETED), completed.alerts.map { it.kind })

        val fault = evaluate(
            status = car(chargeState = ChargeState.FAULT, soc = 46.0),
            memory = AlertMemory(lastChargeState = ChargeState.CHARGING),
        )
        assertEquals(listOf(VehicleAlertKind.CHARGE_FAULT), fault.alerts.map { it.kind })
    }

    @Test
    fun `locked car with open window alerts once per fingerprint`() {
        val signals = mapOf("driverWindowStatus" to "1")
        val first = evaluate(
            status = car(locked = true, signals = signals),
            memory = AlertMemory(),
        )
        assertEquals(listOf(VehicleAlertKind.SECURITY_OPEN), first.alerts.map { it.kind })

        val same = VehicleAlertRules.evaluate(
            status = car(locked = true, signals = signals),
            preferences = AlertPreferences(),
            memory = first.memory,
        )
        assertTrue(same.alerts.isEmpty())
    }

    @Test
    fun `low soc alerts on first drop and re-arms only after hysteresis`() {
        val first = evaluate(status = car(soc = 18.0), memory = AlertMemory())
        assertEquals(listOf(VehicleAlertKind.LOW_SOC), first.alerts.map { it.kind })

        val same = VehicleAlertRules.evaluate(
            status = car(soc = 17.0),
            preferences = AlertPreferences(),
            memory = first.memory,
        )
        assertTrue(same.alerts.isEmpty())

        val recovered = VehicleAlertRules.evaluate(
            status = car(soc = 30.0),
            preferences = AlertPreferences(),
            memory = same.memory,
        )
        assertTrue(recovered.alerts.isEmpty())
        assertEquals(false, recovered.memory.lowSocNotified)

        val again = VehicleAlertRules.evaluate(
            status = car(soc = 19.0),
            preferences = AlertPreferences(),
            memory = recovered.memory,
        )
        assertEquals(listOf(VehicleAlertKind.LOW_SOC), again.alerts.map { it.kind })
    }

    @Test
    fun `disabled alerts advance memory without posting`() {
        val result = evaluate(
            status = car(chargeState = ChargeState.CHARGING, soc = 15.0, locked = true, signals = mapOf("driverWindowStatus" to "1")),
            preferences = AlertPreferences(enabled = false),
            memory = AlertMemory(lastChargeState = ChargeState.IDLE),
        )

        assertTrue(result.alerts.isEmpty())
        assertEquals(ChargeState.CHARGING, result.memory.lastChargeState)
        assertEquals(true, result.memory.lowSocNotified)
        assertEquals(
            "locked:window=true:trunk=false:doors=false",
            result.memory.lastSecurityFingerprint,
        )

        val reopened = VehicleAlertRules.evaluate(
            status = car(locked = true, signals = mapOf("driverWindowStatus" to "1")),
            preferences = AlertPreferences(),
            memory = result.memory,
        )
        assertTrue(reopened.alerts.isEmpty())
    }

    private fun evaluate(
        status: VehicleStatus,
        memory: AlertMemory,
        preferences: AlertPreferences = AlertPreferences(),
    ): AlertEvaluation = VehicleAlertRules.evaluate(status, preferences, memory)

    private fun car(
        chargeState: Int? = ChargeState.IDLE,
        soc: Double? = 55.0,
        locked: Boolean? = true,
        signals: Map<String, String> = emptyMap(),
    ) = VehicleStatus(
        vin = "VIN-TEST",
        capturedAtMs = 2_000L,
        soc = soc,
        rangeKm = 300.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = locked,
        chargeState = chargeState,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = listOf(null, null, null, null),
        latitude = null,
        longitude = null,
        signals = signals,
    )
}
