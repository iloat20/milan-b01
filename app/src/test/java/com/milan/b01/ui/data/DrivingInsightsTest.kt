package com.milan.b01.ui.data

import com.milan.b01.data.ServerTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 驾驶摘要只做服务端逐段行程的算术汇总，不补服务端没有的字段。 */
class DrivingInsightsTest {

    @Test
    fun `weighted average uses distance and duration from latest trips`() {
        val summary = summarizeDriving(
            listOf(
                trip(startMs = 2_000L, distanceKm = 10.0, durationMs = 30 * 60_000L, maxSpeedKmh = 60.0),
                trip(startMs = 1_000L, distanceKm = 40.0, durationMs = 60 * 60_000L, maxSpeedKmh = 90.0),
            ),
        )!!

        assertEquals(2, summary.tripCount)
        assertEquals(50.0, summary.totalDistanceKm, 1e-6)
        // 50 km / 1.5 h = 33.33 km/h，不是两段均速再平均。
        assertEquals(33.333, summary.averageSpeedKmh!!, 0.01)
        assertEquals(90.0, summary.maxSpeedKmh!!, 1e-6)
        assertEquals(2_000L, summary.latestTripAtMs)
        assertEquals(10.0, summary.latestDistanceKm!!, 1e-6)
        assertEquals(30 * 60_000L, summary.latestDurationMs)
    }

    @Test
    fun `invalid samples and missing max speed do not become zero`() {
        val summary = summarizeDriving(
            listOf(
                trip(startMs = 1_000L, distanceKm = 0.0, durationMs = 60 * 60_000L, maxSpeedKmh = 80.0),
                trip(startMs = 2_000L, distanceKm = 8.0, durationMs = 0L, maxSpeedKmh = 80.0),
                trip(startMs = 3_000L, distanceKm = 12.0, durationMs = 30 * 60_000L, maxSpeedKmh = null),
            ),
        )!!

        assertEquals(1, summary.tripCount)
        assertEquals(12.0, summary.totalDistanceKm, 1e-6)
        assertEquals(24.0, summary.averageSpeedKmh!!, 1e-6)
        assertNull(summary.maxSpeedKmh)
    }

    @Test
    fun `empty trip list has no summary`() {
        assertNull(summarizeDriving(emptyList()))
    }

    private fun trip(
        startMs: Long,
        distanceKm: Double,
        durationMs: Long,
        maxSpeedKmh: Double?,
    ): ServerTrip = ServerTrip(
        vin = "LPAB1234567890626",
        startMs = startMs,
        endMs = startMs + durationMs,
        distanceKm = distanceKm,
        maxSpeedKmh = maxSpeedKmh,
    )
}
