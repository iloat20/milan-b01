package com.milan.b01.ui.control

import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.ControlTargetOutcome
import com.milan.b01.data.ControlTargetPhase
import com.milan.b01.data.ConfirmationSource
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import com.milan.b01.data.toTargetOutcome
import com.milan.b01.widget.ControlWidgetCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一出口的防回归：同一个相位，在首页/小组件/磁贴必须是同一套词。
 * 多目标（批量动作）允许部分成功，不能折叠成一个“成功/失败”。
 */
class ControlFeedbackCopyTest {

    @Test
    fun `queued has one word on all three surfaces`() {
        val feedback = controlFeedback(queued = "上锁")!!

        assertEquals("「上锁」已排队，等待自动下发。", ControlFeedbackCopy.banner(feedback)!!.message)
        assertEquals("上锁 已排队", ControlFeedbackCopy.widgetStatus(feedback))
        assertEquals("已排队", ControlFeedbackCopy.tileSubtitle(feedback))
        assertEquals("上锁 已排队", ControlWidgetCopy.statusText(feedback = feedback))
    }

    @Test
    fun `uncertain banner is persistent and tile says result confirming`() {
        val banner = ControlFeedbackCopy.banner(controlFeedback(uncertain = "上锁"))!!

        assertFalse(banner.dismissible)
        assertFalse(banner.autoDismiss)
        assertEquals("结果确认中", ControlFeedbackCopy.tileSubtitle(controlFeedback(uncertain = "上锁")))
        assertEquals(
            "上锁：结果确认中",
            ControlFeedbackCopy.notice(controlFeedback(uncertain = "上锁"))!!.title,
        )
    }

    @Test
    fun `waiting verification keeps the exact existing home copy`() {
        val feedback = verificationFeedback(
            VerificationState(
                label = "上锁",
                phase = VerificationPhase.WAITING,
                reason = UnconfirmedReason.NO_CONFIRMATION,
                sinceMs = 0L,
            ),
        )
        val notice = ControlFeedbackCopy.notice(feedback)!!

        assertEquals("上锁：未确认，可能已执行", notice.title)
        assertTrue(notice.emphasized)
        assertTrue(notice.refresh)
        assertTrue(notice.canRetry)
        assertEquals("刷新车况", notice.actionLabel)
        assertNull(ControlFeedbackCopy.banner(feedback))
    }

    @Test
    fun `targets can be partially confirmed`() {
        val feedback = controlFeedback(
            label = "批量动作",
            targets = listOf(
                ControlTargetOutcome("目标 A", ControlTargetPhase.CONFIRMED),
                ControlTargetOutcome("目标 B", ControlTargetPhase.CONFIRMED),
                ControlTargetOutcome("目标 C", ControlTargetPhase.UNCONFIRMED),
                ControlTargetOutcome("目标 D", ControlTargetPhase.NOT_SENT),
            ),
        )!!

        assertEquals(ControlFeedbackPhase.PARTIAL, feedback.phase)
        val notice = ControlFeedbackCopy.notice(feedback)!!
        assertEquals("批量动作：2/4 已确认", notice.title)
        assertTrue(notice.description.contains("目标 C：未确认"))
        assertTrue(notice.description.contains("目标 D：未下发"))
        assertTrue(notice.description.contains("1 个目标待车辆确认"))
        assertTrue(notice.description.contains("1 个未下发"))
        assertEquals("刷新车况", notice.actionLabel)
        assertEquals("2/4 已确认", ControlFeedbackCopy.widgetStatus(feedback))
        assertEquals("2/4", ControlFeedbackCopy.tileSubtitle(feedback))
    }

    @Test
    fun `all targets confirmed is not partial`() {
        val feedback = controlFeedback(
            label = "批量动作",
            targets = listOf(
                ControlTargetOutcome("目标 A", ControlTargetPhase.CONFIRMED),
                ControlTargetOutcome("目标 B", ControlTargetPhase.CONFIRMED),
            ),
        )!!

        assertEquals(ControlFeedbackPhase.CONFIRMED, feedback.phase)
        assertEquals("批量动作：全部已确认", ControlFeedbackCopy.notice(feedback)!!.title)
        assertEquals("2/2 已确认", ControlFeedbackCopy.widgetStatus(feedback))
        assertEquals("已确认", ControlFeedbackCopy.tileSubtitle(feedback))
    }

    @Test
    fun `all targets not sent is a failure not a pending confirmation`() {
        val feedback = controlFeedback(
            label = "批量动作",
            targets = listOf(
                ControlTargetOutcome("目标 A", ControlTargetPhase.NOT_SENT),
                ControlTargetOutcome("目标 B", ControlTargetPhase.NOT_SENT),
            ),
        )!!
        val notice = ControlFeedbackCopy.notice(feedback)!!

        assertEquals(ControlFeedbackPhase.FAILED, feedback.phase)
        assertEquals("批量动作：0/2 已确认", notice.title)
        assertTrue(notice.description.contains("有 2 个目标未下发"))
        assertEquals("知道了", notice.actionLabel)
        assertFalse(notice.refresh)
        assertEquals("2/2 未下发", ControlFeedbackCopy.widgetStatus(feedback))
        assertEquals("未下发", ControlFeedbackCopy.tileSubtitle(feedback))
    }

    @Test
    fun `receipt maps to target phase without collapsing`() {
        val confirmed = ControlReceipt.Confirmed(
            msgId = "1",
            state = "locked",
            source = ConfirmationSource.GATEWAY,
        )
        assertEquals(ControlTargetPhase.CONFIRMED, confirmed.toTargetOutcome("目标 A").phase)

        val accepted = ControlReceipt.AcceptedUnconfirmed(
            msgId = "2",
            reason = UnconfirmedReason.NO_CONFIRMATION,
        )
        assertEquals(ControlTargetPhase.UNCONFIRMED, accepted.toTargetOutcome("目标 B").phase)

        val notDelivered = ControlReceipt.Failed(
            ControlFailure(ControlFailureKind.NOT_DELIVERED, "网络不可用"),
        )
        assertEquals(ControlTargetPhase.NOT_SENT, notDelivered.toTargetOutcome("目标 C").phase)

        val rejected = ControlReceipt.Failed(
            ControlFailure(ControlFailureKind.VEHICLE_REJECTED, "车辆拒绝"),
        )
        assertEquals(ControlTargetPhase.FAILED, rejected.toTargetOutcome("目标 D").phase)
    }

    @Test
    fun `tile ignores passive info but keeps live control phases`() {
        val info = ControlFeedback(ControlFeedbackPhase.INFO, message = "已同步")
        assertFalse(info.isTilePhase)
        assertTrue(ControlFeedback(ControlFeedbackPhase.QUEUED, label = "上锁").isTilePhase)
        assertTrue(ControlFeedback(ControlFeedbackPhase.UNCONFIRMED, label = "上锁").isTilePhase)
    }
}
