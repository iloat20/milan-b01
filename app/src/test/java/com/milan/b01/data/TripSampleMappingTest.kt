package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripSampleMappingTest {

    @Test
    fun `battery voltage and current use verified signal names with aliases`() {
        assertEquals(
            424.9,
            number(mapOf("batteryVoltage" to "424.9"), "batteryVoltage", "batteryVoltageV")!!,
            0.001,
        )
        assertEquals(
            -8.0,
            number(mapOf("batteryCurrent" to "-8"), "batteryCurrent", "batteryCurrentA")!!,
            0.001,
        )
        assertEquals(
            400.0,
            number(mapOf("packVoltage" to "400.0"), "batteryVoltage", "packVoltage")!!,
            0.001,
        )
        assertNull(number(mapOf("batteryVoltage" to "null"), "batteryVoltage"))
        assertNull(number(mapOf("batteryVoltage" to " "), "batteryVoltage"))
    }

    @Test
    fun `entity keeps the sampled facts used by the trip builder`() {
        val entity = TripSampleEntity(
            vin = "LPAB1234567890626",
            atMs = 1_763_359_380_000L,
            speedKmh = 45.0,
            soc = 98.5,
            rangeKm = 497.0,
            odometerKm = 1200.4,
            packVoltageV = 424.9,
            packCurrentA = -8.0,
            latitude = 25.95,
            longitude = 115.78,
            charging = false,
            gear = "D",
        )

        val point = entity.toPoint()

        assertEquals(45.0, point.speedKmh!!, 0.001)
        assertEquals(98.5, point.soc!!, 0.001)
        assertEquals(497.0, point.rangeKm!!, 0.001)
        assertEquals(1200.4, point.odometerKm!!, 0.001)
        assertEquals(424.9, point.packVoltageV!!, 0.001)
        assertEquals(-8.0, point.packCurrentA!!, 0.001)
        assertEquals("D", point.gear)
        assertEquals(false, point.charging)
    }
}
