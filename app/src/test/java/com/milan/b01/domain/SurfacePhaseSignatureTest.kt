package com.milan.b01.domain

import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 相位指纹：控车收口不改车况字段，如果不进推送指纹，30 秒轮询会判定"内容没变"，
 * 桌面就停在上一个相位（最常见的是"执行中"永远不结束）。
 */
class SurfacePhaseSignatureTest {

    @Test
    fun `idle and executing differ`() {
        val idle = StatusSnapshot(vin = "VIN-A", locked = true)
        val executing = idle.copy(pendingLabel = "解锁", pendingAtMs = 1_000L)
        assertNotEquals(SurfacePhaseSignature.of(idle), SurfacePhaseSignature.of(executing))
    }

    @Test
    fun `executing and queued differ`() {
        val executing = StatusSnapshot(vin = "VIN-A", pendingLabel = "解锁")
        val queued = executing.copy(pendingLabel = null, queuedLabel = "解锁")
        assertNotEquals(SurfacePhaseSignature.of(executing), SurfacePhaseSignature.of(queued))
    }

    @Test
    fun `verification phase changes the fingerprint`() {
        val waiting = StatusSnapshot(
            vin = "VIN-A",
            verification = VerificationState("解锁", VerificationPhase.WAITING),
        )
        val failed = waiting.copy(verification = VerificationState("解锁", VerificationPhase.FAILED))
        assertNotEquals(SurfacePhaseSignature.of(waiting), SurfacePhaseSignature.of(failed))
    }

    @Test
    fun `result message changes the fingerprint`() {
        val silent = StatusSnapshot(vin = "VIN-A")
        val message = silent.copy(controlMessage = "车端未响应", controlFailed = true)
        assertNotEquals(SurfacePhaseSignature.of(silent), SurfacePhaseSignature.of(message))
    }

    @Test
    fun `same phase is stable`() {
        val snapshot = StatusSnapshot(vin = "VIN-A", pendingLabel = "解锁", pendingAtMs = 5L)
        assertEquals(SurfacePhaseSignature.of(snapshot), SurfacePhaseSignature.of(snapshot))
        assertEquals("-", SurfacePhaseSignature.of(null))
    }
}
