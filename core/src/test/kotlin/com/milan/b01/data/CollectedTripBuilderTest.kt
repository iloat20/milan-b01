package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectedTripBuilderTest {

    private val base = 1_700_000_000_000L

    @Test
    fun `two kilometre trip integrates voltage and current into 0_19 kWh`() {
        val samples = (0..11).map { minute ->
            TripSamplePoint(
                atMs = base + minute * 60_000L,
                speedKmh = if (minute == 5) 45.0 else 32.0,
                soc = if (minute < 6) 99.0 else 98.0,
                rangeKm = if (minute < 6) 500.0 else 497.0,
                odometerKm = 1000.0 + minute * (2.0 / 11.0),
                packVoltageV = 400.0,
                packCurrentA = 2.6,
                latitude = 25.95,
                longitude = 115.78,
            )
        }

        val trips = TripSampleBuilder.build(samples)

        assertEquals(1, trips.size)
        val trip = trips.single()
        assertEquals(2.0, trip.distanceKm, 0.001)
        assertEquals(11 * 60_000L, trip.durationMs)
        assertEquals(0.1907, trip.energyKwh!!, 0.0005)
        assertEquals(45.0, trip.maxSpeedKmh!!, 0.001)
        assertEquals(1.0, trip.socDrop!!, 0.001)
        assertEquals(3.0, trip.rangeDropKm!!, 0.001)
        assertEquals(9.53, trip.efficiencyKwhPer100Km!!, 0.01)
        assertNull(trip.startAddress)
        assertNull(trip.endAddress)
    }

    @Test
    fun `missing voltage or current leaves energy null instead of estimating`() {
        val samples = (0..4).map { minute ->
            TripSamplePoint(
                atMs = base + minute * 60_000L,
                speedKmh = 30.0,
                soc = 80.0 - minute * 0.5,
                odometerKm = 200.0 + minute * 0.5,
                packVoltageV = if (minute % 2 == 0) 400.0 else null,
                packCurrentA = 3.0,
            )
        }

        val trip = TripSampleBuilder.build(samples).single()

        assertNull(trip.energyKwh)
        assertNull(trip.efficiencyKwhPer100Km)
    }

    @Test
    fun `parking for ten minutes ends the trip and a later drive becomes a second trip`() {
        val samples = mutableListOf<TripSamplePoint>()
        // 第一段：0–3 分钟行驶，里程 +1.2 km
        for (minute in 0..3) {
            samples += TripSamplePoint(
                atMs = base + minute * 60_000L,
                speedKmh = 30.0,
                odometerKm = 100.0 + minute * 0.4,
                soc = 90.0,
            )
        }
        // 停车 12 分钟（超过 10 分钟阈值）
        for (minute in 4..15) {
            samples += TripSamplePoint(
                atMs = base + minute * 60_000L,
                speedKmh = 0.0,
                odometerKm = 101.2,
                soc = 90.0,
            )
        }
        // 第二段：16–19 分钟行驶，里程 +1.2 km
        for (minute in 16..19) {
            samples += TripSamplePoint(
                atMs = base + minute * 60_000L,
                speedKmh = 40.0,
                odometerKm = 101.2 + (minute - 16) * 0.4,
                soc = 89.0,
            )
        }

        val trips = TripSampleBuilder.build(samples)

        assertEquals(2, trips.size)
        assertEquals(1.2, trips[1].distanceKm, 0.001)
        assertEquals(1.2, trips[0].distanceKm, 0.001)
        assertTrue(trips[0].startMs > trips[1].startMs)
    }

    @Test
    fun `short trip under one kilometre is discarded`() {
        val samples = (0..3).map { minute ->
            TripSamplePoint(
                atMs = base + minute * 60_000L,
                speedKmh = 20.0,
                odometerKm = 50.0 + minute * 0.1,
                soc = 70.0,
            )
        }

        assertTrue(TripSampleBuilder.build(samples).isEmpty())
    }

    @Test
    fun `charging samples do not contribute to trip energy`() {
        val samples = (0..5).map { minute ->
            TripSamplePoint(
                atMs = base + minute * 60_000L,
                speedKmh = 20.0,
                odometerKm = 10.0 + minute * 0.4,
                packVoltageV = 400.0,
                packCurrentA = 5.0,
                charging = true,
            )
        }

        val trip = TripSampleBuilder.build(samples).single()

        assertNull(trip.energyKwh)
    }
}
