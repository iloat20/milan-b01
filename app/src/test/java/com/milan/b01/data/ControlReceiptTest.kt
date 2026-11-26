package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 回执 → 队列终态的唯一映射。
 *
 * 这里锁死本次修复的核心：**"已发出但未确认"绝不能被映射成成功终态**。
 */
class ControlReceiptTest {

    @Test
    fun `accepted unconfirmed never becomes a success terminal state`() {
        val receipt = ControlReceipt.AcceptedUnconfirmed(
            msgId = "msg-1",
            reason = UnconfirmedReason.NO_CONFIRMATION,
        )

        assertEquals(ControlQueueStatus.SENT_UNCONFIRMED, receipt.toQueueStatus())
        assertFalse(receipt.toQueueStatus() in ControlQueueStatus.TERMINAL)
    }

    @Test
    fun `confirmation source decides the terminal state`() {
        assertEquals(
            ControlQueueStatus.SUCCEEDED,
            ControlReceipt.Confirmed("msg", "已完成", ConfirmationSource.GATEWAY).toQueueStatus(),
        )
        assertEquals(
            ControlQueueStatus.EXECUTED,
            ControlReceipt.Confirmed(null, "车辆状态已确认", ConfirmationSource.TELEMETRY).toQueueStatus(),
        )
    }

    @Test
    fun `missing receipt id is an unconfirmed reason not a failure`() {
        val receipt = ControlReceipt.AcceptedUnconfirmed(null, UnconfirmedReason.NO_RECEIPT_ID)
        assertEquals(ControlQueueStatus.SENT_UNCONFIRMED, receipt.toQueueStatus())
    }

    @Test
    fun `failed receipt maps to the failed terminal state`() {
        val receipt = ControlReceipt.Failed(
            ControlFailure(
                kind = ControlFailureKind.VEHICLE_REJECTED,
                userMessage = "车辆当前状态不允许上锁",
            ),
        )
        assertEquals(ControlQueueStatus.FAILED, receipt.toQueueStatus())
    }
}
