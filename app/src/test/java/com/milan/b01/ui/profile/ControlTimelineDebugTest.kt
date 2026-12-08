package com.milan.b01.ui.profile

import com.milan.b01.control.ControlTimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/** 时间线单行格式化：相邻阶段毫秒差，未到达记 “—”。 */
class ControlTimelineDebugTest {

    @Test
    fun `formats consecutive deltas and dashes missing stages`() {
        val entry = ControlTimelineEntry(
            pendingId = 12,
            label = "上锁",
            submitAtMs = 1_000L,
            claimAtMs = 1_120L,
            sendAtMs = 1_200L,
            ackAtMs = 1_500L,
            effectAtMs = 1_500L,
            verifyAtMs = 0L,
        )

        assertEquals("#12 上锁 120ms → 80ms → 300ms → 0ms → —", formatTimelineEntry(entry))
    }

    @Test
    fun `entry with no stages is all dashes`() {
        val entry = ControlTimelineEntry(pendingId = 3, label = "寻车")
        assertEquals("#3 寻车 — → — → — → — → —", formatTimelineEntry(entry))
    }
}
