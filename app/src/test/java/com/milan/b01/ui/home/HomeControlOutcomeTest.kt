package com.milan.b01.ui.home

import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.StatusOptimism
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import com.milan.b01.domain.ControlOutcome
import com.milan.b01.protocol.CommandKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页控车结果的字段级映射：锁图标读 status.locked，不能只补 signals。 */
class HomeControlOutcomeTest {

    private val locked = StatusMapper.map(
        vin = "VIN",
        capturedAtMs = 1_000L,
        signals = mapOf("driverDoorLockStatus" to "1"),
    )

    @Test
    fun `completed unlock flips the field and the raw signal`() {
        val optimistic = HomeUiState(
            status = StatusOptimism.applyTo(locked, "解锁"),
            runningCommand = CommandKey.Static.UNLOCK,
        )

        val next = optimistic.afterControlOutcome(
            outcome = ControlOutcome.Completed,
            commandLabel = "解锁",
            momentary = false,
            baseline = locked,
        )

        assertEquals(false, next.status?.locked)
        assertEquals("0", next.status?.signals?.get("driverDoorLockStatus"))
        assertEquals(null, next.runningCommand)
    }

    @Test
    fun `unconfirmed keeps the optimistic lock and exposes the waiting card`() {
        val optimistic = HomeUiState(
            status = StatusOptimism.applyTo(locked, "解锁"),
            runningCommand = CommandKey.Static.UNLOCK,
        )
        val verification = VerificationState(
            label = "解锁",
            phase = VerificationPhase.WAITING,
            reason = UnconfirmedReason.NO_CONFIRMATION,
            sinceMs = 2_000L,
        )

        val next = optimistic.afterControlOutcome(
            outcome = ControlOutcome.Unconfirmed(UnconfirmedReason.NO_CONFIRMATION),
            commandLabel = "解锁",
            momentary = false,
            baseline = locked,
            mirrorSnapshot = StatusSnapshot(verification = verification),
        )

        assertFalse(next.status?.locked == true)
        assertEquals("解锁", next.verification?.label)
        assertEquals(null, next.runningCommand)
    }

    @Test
    fun `failed command restores the pre-click lock state`() {
        val optimistic = HomeUiState(
            status = StatusOptimism.applyTo(locked, "解锁"),
            runningCommand = CommandKey.Static.UNLOCK,
        )
        val failure = ControlFailure(ControlFailureKind.REQUEST_REJECTED, "请求未送达")

        val next = optimistic.afterControlOutcome(
            outcome = ControlOutcome.Failed(failure),
            commandLabel = "解锁",
            momentary = false,
            baseline = locked,
        )

        assertTrue(next.status?.locked == true)
        assertEquals("1", next.status?.signals?.get("driverDoorLockStatus"))
        assertEquals("请求未送达", next.controlMessage)
        assertTrue(next.controlFailed)
    }

    @Test
    fun `failed command never overwrites a fresher polled frame`() {
        // 点击前的基线是 1s 的旧帧；等待网络期间首页轮询已经拿到 5s 的新帧。
        val baseline = locked.copy(receivedAtMs = 1_000L)
        val fresher = locked.copy(
            receivedAtMs = 5_000L,
            soc = 42.0,
            locked = false,
            signals = mapOf("driverDoorLockStatus" to "0"),
        )
        val current = HomeUiState(status = fresher, runningCommand = CommandKey.Static.LOCK)

        val next = current.afterControlOutcome(
            outcome = ControlOutcome.Failed(
                ControlFailure(ControlFailureKind.REQUEST_REJECTED, "请求未送达"),
            ),
            commandLabel = "上锁",
            momentary = false,
            baseline = baseline,
        )

        assertEquals("轮询已经写入更新车况，不能回滚成点击前的旧帧", fresher, next.status)
        assertFalse(next.status?.locked == true)
        assertEquals(42.0, next.status?.soc)
    }

    @Test
    fun `queued command also keeps a fresher polled frame`() {
        val baseline = locked.copy(receivedAtMs = 1_000L)
        val fresher = locked.copy(receivedAtMs = 5_000L, locked = false)
        val next = HomeUiState(status = fresher, runningCommand = CommandKey.Static.UNLOCK).afterControlOutcome(
            outcome = ControlOutcome.Queued("网络恢复后自动补发"),
            commandLabel = "解锁",
            momentary = false,
            baseline = baseline,
        )

        assertEquals(fresher, next.status)
    }

    @Test
    fun `revert does not revive a baseline when current status is gone`() {
        val next = HomeUiState(status = null, runningCommand = CommandKey.Static.UNLOCK).afterControlOutcome(
            outcome = ControlOutcome.Failed(
                ControlFailure(ControlFailureKind.REQUEST_REJECTED, "请求未送达"),
            ),
            commandLabel = "解锁",
            momentary = false,
            baseline = locked,
        )

        assertEquals("当前没有车况时不能把点击前的帧复活成最新", null, next.status)
    }

    @Test
    fun `revert without baseline keeps the new frame that arrived while waiting`() {
        val fresher = locked.copy(receivedAtMs = 5_000L, locked = false)
        val next = HomeUiState(status = fresher, runningCommand = CommandKey.Static.UNLOCK).afterControlOutcome(
            outcome = ControlOutcome.Failed(
                ControlFailure(ControlFailureKind.REQUEST_REJECTED, "请求未送达"),
            ),
            commandLabel = "解锁",
            momentary = false,
            baseline = null,
        )

        assertEquals(fresher, next.status)
    }
}
