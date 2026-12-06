package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** effect 只能覆盖不比它新的遥测；否则旧的“解锁/上锁”推断会盖住车端新回报。 */
class StatusOptimismTest {

    @Test
    fun `effect cannot cover telemetry captured after it`() {
        assertFalse(StatusOptimism.effectCovers(dataCapturedAtMs = 2_000L, effectAtMs = 1_000L))
    }

    @Test
    fun `effect covers older and same-instant telemetry`() {
        assertTrue(StatusOptimism.effectCovers(dataCapturedAtMs = 1_000L, effectAtMs = 2_000L))
        assertTrue(StatusOptimism.effectCovers(dataCapturedAtMs = 2_000L, effectAtMs = 2_000L))
    }

    @Test
    fun `missing timestamps keep legacy optimistic behavior`() {
        assertTrue(StatusOptimism.effectCovers(dataCapturedAtMs = 0L, effectAtMs = 2_000L))
        assertTrue(StatusOptimism.effectCovers(dataCapturedAtMs = 2_000L, effectAtMs = 0L))
    }

    @Test
    fun `data time takes the earlier of capture and receive time`() {
        // 服务端时钟快：capturedAt 很新，但本机接收时间更早，不能让 effect 被误判过期。
        assertEquals(1_000L, StatusOptimism.dataTime(capturedAtMs = 9_000L, receivedAtMs = 1_000L))
        // 服务端时钟慢：capturedAt 很旧，本机接收时间也不能把旧快照洗成新证据。
        assertEquals(1_000L, StatusOptimism.dataTime(capturedAtMs = 1_000L, receivedAtMs = 9_000L))
        assertEquals(2_000L, StatusOptimism.dataTime(capturedAtMs = 2_000L, receivedAtMs = 2_000L))
    }

    @Test
    fun `data time falls back when one side is missing`() {
        assertEquals(2_000L, StatusOptimism.dataTime(capturedAtMs = 2_000L, receivedAtMs = 0L))
        assertEquals(2_000L, StatusOptimism.dataTime(capturedAtMs = 0L, receivedAtMs = 2_000L))
        assertEquals(0L, StatusOptimism.dataTime(capturedAtMs = 0L, receivedAtMs = 0L))
    }

    @Test
    fun `receive-time fallback is not evidence that telemetry is newer than an effect`() {
        assertEquals(
            0L,
            StatusOptimism.dataTime(
                capturedAtMs = 9_000L,
                receivedAtMs = 9_000L,
                capturedAtSource = CapturedAtSource.RECEIVE_TIME_FALLBACK,
            ),
        )
    }
}
