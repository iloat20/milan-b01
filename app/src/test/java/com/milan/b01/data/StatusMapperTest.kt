package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 信号表解码 + 状态映射：胎压单位、充电判定、地理位置。org.json 由 Robolectric 提供真实实现。 */
@RunWith(RobolectricTestRunner::class)
class StatusMapperTest {

    @Test
    fun `decode maps numeric ids and keeps named keys`() {
        val json = org.json.JSONObject()
            .put("2", "115.810761")
            .put("3", "25.589074")
            .put("soc", "38")
            .put("preciseSoc", "38.1")
            .put("totalMileage", "6101")

        val decoded = SignalTable.decode(json)

        assertEquals("115.810761", decoded["longitude"])
        assertEquals("25.589074", decoded["latitude"])
        assertEquals("38", decoded["soc"])
        assertEquals("6101", decoded["totalMileage"])
    }

    @Test
    fun `pressure above ten is treated as kpa`() {
        assertEquals(2.5, StatusMapper.normalisePressure(250.0)!!, 0.001)
        assertEquals(2.51, StatusMapper.normalisePressure(2.51)!!, 0.001)
        assertNull(StatusMapper.normalisePressure(null))
    }

    @Test
    fun `map builds status with charging flag`() {
        val signals = mapOf(
            "soc" to "38",
            "preciseSoc" to "38.1",
            "expectedMileage" to "193",
            "totalMileage" to "6101",
            "chargeState" to "1",
            "chargeRemainTime" to "405",
            "driverDoorLockStatus" to "1",
            "gearStatus" to "0",
            "leftFrontTirePressure" to "250",
            "rightFrontTirePressure" to "251",
            "leftRearTirePressure" to "266",
            "rightRearTirePressure" to "261",
        )

        val status = StatusMapper.map("LLNC0A1B2CD000000", 1_700_000_000_000L, signals)

        assertEquals(38.0, status.soc!!, 0.001)
        assertEquals(193.0, status.rangeKm!!, 0.001)
        assertEquals(6101.0, status.odometerKm!!, 0.001)
        assertEquals(405.0, status.chargeRemainMinutes!!, 0.001)
        assertTrue(status.isCharging)
        assertEquals(true, status.locked)
        // 原始值 250/251/266/261 为 kPa，映射后应按 bar 展示，但 StatusMapper 保留原值由界面换算。
        assertEquals(listOf(250.0, 251.0, 266.0, 261.0), status.tyrePressures)
    }
}
