package com.milan.b01.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlTimelineTest {

    @Test
    fun `marks each stage onto one entry`() {
        val timeline = ControlTimeline()
        timeline.mark(7L, "上锁", ControlStage.SUBMIT, 100L)
        timeline.mark(7L, "上锁", ControlStage.CLAIM, 110L)
        timeline.mark(7L, "上锁", ControlStage.SEND, 120L)
        timeline.mark(7L, "上锁", ControlStage.ACK, 1_000L)
        timeline.mark(7L, "上锁", ControlStage.EFFECT, 1_001L)
        timeline.mark(7L, "上锁", ControlStage.VERIFY, 2_000L)

        val entry = timeline.snapshot().single()
        assertEquals("上锁", entry.label)
        assertEquals(100L, entry.submitAtMs)
        assertEquals(110L, entry.claimAtMs)
        assertEquals(120L, entry.sendAtMs)
        assertEquals(1_000L, entry.ackAtMs)
        assertEquals(1_001L, entry.effectAtMs)
        assertEquals(2_000L, entry.verifyAtMs)
    }

    @Test
    fun `later mark of same stage overwrites timestamp`() {
        val timeline = ControlTimeline()
        timeline.mark(7L, "上锁", ControlStage.SEND, 100L)
        timeline.mark(7L, "上锁", ControlStage.SEND, 150L)
        assertEquals(150L, timeline.snapshot().single().sendAtMs)
    }

    @Test
    fun `keeps only most recent 50 entries`() {
        val timeline = ControlTimeline()
        repeat(60) { timeline.mark(it.toLong(), "上锁", ControlStage.SUBMIT, it.toLong()) }
        assertEquals(ControlTimeline.MAX_ENTRIES, timeline.snapshot().size)
        // 最老的 10 条已被淘汰；第 10 条（id=10）应保留。
        val ids = timeline.snapshot().map { it.pendingId }.toSet()
        assertTrue(10L in ids)
        assertTrue(0L !in ids)
    }

    @Test
    fun `zero pending id is ignored`() {
        val timeline = ControlTimeline()
        timeline.mark(0L, "上锁", ControlStage.SUBMIT, 100L)
        assertTrue(timeline.snapshot().isEmpty())
    }

    @Test
    fun `format line carries every stage`() {
        val entry = ControlTimelineEntry(
            pendingId = 7L,
            label = "上锁",
            submitAtMs = 100L,
            claimAtMs = 110L,
            sendAtMs = 120L,
            ackAtMs = 1_000L,
            effectAtMs = 1_001L,
            verifyAtMs = 2_000L,
        )
        assertEquals(
            "Milan control 7 submit=100 claim=110 send=120 ack=1000 effect=1001 verify=2000",
            ControlTimeline.formatLine(entry),
        )
    }
}
