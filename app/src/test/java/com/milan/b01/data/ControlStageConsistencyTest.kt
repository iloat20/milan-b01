package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [ControlStageConsistency] 的纯判定回归：队列行状态与镜像相位槽位必须同阶段。
 * 不碰 Android / Room，数据类直接构造，便于在随机中断验收里复用同一条断言。
 */
class ControlStageConsistencyTest {

    private fun row(status: String) = PendingControlCommand(
        id = 7L,
        commandType = "解锁",
        vehicleId = VIN,
        createdAt = 0L,
        status = status,
        expiresAtMs = Long.MAX_VALUE,
    )

    @Test
    fun `terminal row must not retain any transient slot`() {
        val terminal = listOf(
            ControlQueueStatus.SUCCEEDED,
            ControlQueueStatus.EXECUTED,
            ControlQueueStatus.FAILED,
            ControlQueueStatus.UNVERIFIED,
            ControlQueueStatus.CANCELLED,
            ControlQueueStatus.EXPIRED,
        )
        val withTransient = StatusSnapshot(pendingLabel = "解锁", queuedLabel = "上锁", uncertainLabel = "解锁")
        for (status in terminal) {
            assertEquals("终态 $status 不应残留执行中/排队/确认中", "终态行 $status 仍残留在途相位", ControlStageConsistency.mismatch(row(status), withTransient))
        }
    }

    @Test
    fun `terminal row with no transient slot is consistent`() {
        val snapshot = StatusSnapshot(controlMessage = "已执行")
        assertNull(ControlStageConsistency.mismatch(row(ControlQueueStatus.SUCCEEDED), snapshot))
    }

    @Test
    fun `running row needs the in-flight pending slot`() {
        assertEquals("RUNNING 行缺少执行中相位", ControlStageConsistency.mismatch(row(ControlQueueStatus.RUNNING), StatusSnapshot()))
        assertNull(
            ControlStageConsistency.mismatch(
                row(ControlQueueStatus.RUNNING),
                StatusSnapshot(pendingLabel = "解锁"),
            ),
        )
    }

    @Test
    fun `pending row needs queued or pending slot`() {
        assertNull(
            ControlStageConsistency.mismatch(
                row(ControlQueueStatus.PENDING),
                StatusSnapshot(queuedLabel = "解锁"),
            ),
        )
    }

    @Test
    fun `uncertain row needs the uncertain slot`() {
        assertEquals("UNCERTAIN 行缺少结果确认中相位", ControlStageConsistency.mismatch(row(ControlQueueStatus.UNCERTAIN), StatusSnapshot()))
        assertNull(
            ControlStageConsistency.mismatch(
                row(ControlQueueStatus.UNCERTAIN),
                StatusSnapshot(uncertainLabel = "解锁"),
            ),
        )
    }

    @Test
    fun `sent unconfirmed row needs waiting verification slot`() {
        assertEquals(
            "SENT_UNCONFIRMED 行缺少待确认相位",
            ControlStageConsistency.mismatch(row(ControlQueueStatus.SENT_UNCONFIRMED), StatusSnapshot()),
        )
        val waiting = StatusSnapshot(verification = VerificationState(label = "解锁", phase = VerificationPhase.WAITING))
        assertNull(ControlStageConsistency.mismatch(row(ControlQueueStatus.SENT_UNCONFIRMED), waiting))
    }

    private companion object {
        const val VIN = "TESTVIN0000000001"
    }
}
