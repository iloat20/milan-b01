package com.milan.b01.ui.home

import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** "已发出、待确认"的文案：不能说成功，也不能把"无法确认"说成失败。 */
class HomeControlCopyTest {

    @Test
    fun `waiting copy says sent and not confirmed`() {
        val waiting = state(VerificationPhase.WAITING, UnconfirmedReason.NO_CONFIRMATION)

        assertEquals("上锁：已发出，待车辆确认", verificationTitle(waiting))
        assertFalse(verificationTitle(waiting).contains("成功"))
        assertFalse(verificationBody(waiting).contains("失败"))
    }

    @Test
    fun `missing receipt id has its own explanation`() {
        val noId = state(VerificationPhase.WAITING, UnconfirmedReason.NO_RECEIPT_ID)
        val noConfirm = state(VerificationPhase.WAITING, UnconfirmedReason.NO_CONFIRMATION)

        assertNotEquals(verificationBody(noId), verificationBody(noConfirm))
        assertEquals("刷新车况", verificationActionLabel(noId))
    }

    @Test
    fun `failed and unverified are different messages`() {
        val failed = state(VerificationPhase.FAILED)
        val unverified = state(VerificationPhase.UNVERIFIED)

        assertEquals("上锁：未确认生效", verificationTitle(failed))
        assertEquals("上锁：已发出，无法确认", verificationTitle(unverified))
        assertNotEquals(verificationBody(failed), verificationBody(unverified))
        assertEquals("知道了", verificationActionLabel(unverified))
    }

    private fun state(
        phase: VerificationPhase,
        reason: UnconfirmedReason? = null,
    ) = VerificationState(label = "上锁", phase = phase, reason = reason, sinceMs = 0L)
}
