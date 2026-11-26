package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数据页窗口入界：会话按结束时间入窗，跨窗口开始的那次充电要整段保留。
 *
 * 这组用例直接打生产用的 [HistoryAggregator]，不再维护一套独立的窗口过滤实现。
 */
class HistoryWindowTest {

    private val vin = "VIN-WINDOW"
    private val dayMs = 86_400_000L
    private val now = 1_600_000_000_000L

    @Test
    fun `session ending exactly at the window edge is kept`() {
        val start = now - 8 * dayMs
        val end = now - 7 * dayMs
        val samples = listOf(
            sample(start, soc = 20.0),
            sample(end, soc = 80.0),
        )

        val snapshot = HistoryAggregator.aggregate(samples, days = 7, nowMs = now)

        assertEquals(1, snapshot.sessions.size)
        assertEquals(start, snapshot.sessions[0].startMs)
        assertEquals(end, snapshot.sessions[0].endMs)
        assertEquals(60.0, snapshot.sessions[0].gainSoc, 1e-6)
    }

    @Test
    fun `session starting before the window and ending inside is kept whole`() {
        val start = now - 9 * dayMs
        val end = now - 6 * dayMs
        val samples = listOf(
            sample(start, soc = 20.0),
            sample(end, soc = 80.0),
        )

        val snapshot = HistoryAggregator.aggregate(samples, days = 7, nowMs = now)

        assertEquals(1, snapshot.sessions.size)
        assertEquals(start, snapshot.sessions[0].startMs)
        assertEquals(end, snapshot.sessions[0].endMs)
    }

    @Test
    fun `session ending before the window is dropped`() {
        val start = now - 9 * dayMs
        val end = now - 7 * dayMs - 60 * 60_000L
        val samples = listOf(
            sample(start, soc = 20.0),
            sample(end, soc = 80.0),
        )

        val snapshot = HistoryAggregator.aggregate(samples, days = 7, nowMs = now)

        assertTrue(snapshot.sessions.isEmpty())
    }

    private fun sample(atMs: Long, soc: Double) = Sample(
        vin = vin,
        atMs = atMs,
        soc = soc,
        charging = true,
        odometerKm = 5_000.0,
    )
}
