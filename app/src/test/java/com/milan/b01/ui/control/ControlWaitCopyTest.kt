package com.milan.b01.ui.control

import com.milan.b01.data.ControlTargetOutcome
import com.milan.b01.data.ControlTargetPhase
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 等待期分级与三处文案一致性的防回归。
 *
 * - 时间窗边界：2.9 / 3.0 / 29.9 / 30.0 / 89.9 / 90.0 / 90.1 秒；
 * - 同一组快照输入，首页 / 小组件 / 磁贴必须从同一个反馈派生，主行与短行同出一词表；
 * - UNCONFIRMED 出“未确认，可能已执行”，并保留既有“刷新车况”重试入口。
 */
class ControlWaitCopyTest {

    private val now = 1_000_000L

    // ---------- 时间窗边界 ----------

    @Test
    fun `wait windows split at 3s 30s 90s`() {
        assertEquals(ControlWaitTier.SENDING, ControlWaitWindows.tier(2_900))
        assertEquals(ControlWaitTier.WAKING, ControlWaitWindows.tier(3_000))
        assertEquals(ControlWaitTier.WAKING, ControlWaitWindows.tier(29_900))
        assertEquals(ControlWaitTier.WAITING_ACK, ControlWaitWindows.tier(30_000))
        assertEquals(ControlWaitTier.WAITING_ACK, ControlWaitWindows.tier(89_900))
        assertEquals(ControlWaitTier.WAITING_ACK, ControlWaitWindows.tier(90_000))
        assertEquals(ControlWaitTier.UNCONFIRMED, ControlWaitWindows.tier(90_100))
    }

    @Test
    fun `feedback tier uses startedAtMs and clamps missing timestamp`() {
        val fresh = controlFeedback(running = "上锁", startedAtMs = now - 2_000L)!!
        assertEquals(ControlWaitTier.SENDING, fresh.waitTier(now))

        val waking = controlFeedback(running = "上锁", startedAtMs = now - 5_000L)!!
        assertEquals(ControlWaitTier.WAKING, waking.waitTier(now))

        // 旧路径/快照缺时间戳：按第一档，不拿 now−0 误判成超时。
        val noStamp = controlFeedback(running = "上锁")!!
        assertEquals(ControlWaitTier.SENDING, noStamp.waitTier(now))
    }

    // ---------- 4 段进度环阶段推导 ----------

    @Test
    fun `stage maps phase to four ring segments`() {
        assertEquals(ControlStage.QUEUED, controlFeedback(queued = "上锁")!!.stage)
        assertEquals(0.25f, controlFeedback(queued = "上锁")!!.stage.fraction, 0.001f)

        assertEquals(ControlStage.DISPATCHING, controlFeedback(running = "上锁")!!.stage)
        assertEquals(0.5f, controlFeedback(running = "上锁")!!.stage.fraction, 0.001f)

        assertEquals(ControlStage.AWAITING, controlFeedback(uncertain = "上锁")!!.stage)
        assertEquals(
            ControlStage.AWAITING,
            controlFeedback(verification = VerificationState("上锁", VerificationPhase.WAITING))!!.stage,
        )
        assertEquals(0.75f, controlFeedback(uncertain = "上锁")!!.stage.fraction, 0.001f)

        val confirmed = controlFeedback(
            label = "批量",
            targets = listOf(ControlTargetOutcome("A", ControlTargetPhase.CONFIRMED)),
        )!!
        assertEquals(ControlStage.DONE, confirmed.stage)
        assertEquals(1f, confirmed.stage.fraction, 0.001f)

        val failed = controlFeedback(message = "请求未送达", failed = true)!!
        assertEquals(ControlStage.FAILED, failed.stage)
        assertEquals(0f, failed.stage.fraction, 0.001f)

        assertEquals(ControlStage.IDLE, controlFeedback(message = "已同步")!!.stage)
    }

    // ---------- 三处文案一致性（对照表驱动） ----------

    @Test
    fun `same snapshot yields one wording across home widget tile`() {
        val fixtures = listOf(
            // 0–3s：正在下发
            snapshot(pendingLabel = "上锁", pendingAtMs = now - 1_000L),
            // 3–30s：正在唤醒车辆（休眠唤醒典型形态，最长到 30 秒）
            snapshot(pendingLabel = "上锁", pendingAtMs = now - 5_000L),
            // 30–90s：已下发，等待车辆确认
            snapshot(pendingLabel = "上锁", pendingAtMs = now - 45_000L),
            // 超预算：未确认，可能已执行
            snapshot(pendingLabel = "上锁", pendingAtMs = now - 95_000L),
            snapshot(queuedLabel = "上锁"),
            snapshot(uncertainLabel = "上锁"),
            snapshot(
                verification = VerificationState(
                    label = "上锁",
                    phase = VerificationPhase.WAITING,
                    reason = UnconfirmedReason.NO_CONFIRMATION,
                    sinceMs = now - 60_000L,
                ),
            ),
            snapshot(controlMessage = "操作密码不正确，请重新输入后再试。", controlFailed = true),
        )

        fixtures.forEach { snap ->
            val copy = snap.surfaceCopy(now)
            assertNotNull("快照应能派生出反馈：$snap", copy)
            copy!!
            // 磁贴短行必须与等待分级同出一词表；主行口径在各自专项用例里核对。
            copy.tier?.let { tier ->
                assertEquals(ControlWaitCopy.short(tier), copy.tileLine)
            }
        }
    }

    @Test
    fun `queued wording agrees on all three surfaces`() {
        val copy = snapshot(queuedLabel = "上锁").surfaceCopy(now)!!

        assertEquals("「上锁」已排队，等待自动下发。", copy.homeLine)
        assertEquals("上锁 已排队", copy.widgetLine)
        assertEquals("已排队", copy.tileLine)
        assertEquals(ControlStage.QUEUED, copy.stage)
        assertFalse(copy.canRetry)
    }

    @Test
    fun `uncertain wording agrees on all three surfaces`() {
        val copy = snapshot(uncertainLabel = "上锁").surfaceCopy(now)!!

        assertEquals("「上锁」结果确认中，请稍后刷新车况。", copy.homeLine)
        assertEquals("上锁 结果确认中", copy.widgetLine)
        assertEquals("结果确认中", copy.tileLine)
        assertEquals(ControlStage.AWAITING, copy.stage)
    }

    // ---------- UNCONFIRMED 文案与重试入口 ----------

    @Test
    fun `unconfirmed says may have executed and keeps refresh retry`() {
        val verification = VerificationState(
            label = "上锁",
            phase = VerificationPhase.WAITING,
            reason = UnconfirmedReason.NO_CONFIRMATION,
            sinceMs = now - 60_000L,
        )
        val feedback = verificationFeedback(verification)
        val copy = feedback.surfaceCopy(now)
        val notice = ControlFeedbackCopy.notice(feedback)!!

        assertEquals("上锁：未确认，可能已执行", notice.title)
        assertTrue(notice.canRetry)
        assertTrue(notice.refresh)
        assertEquals("刷新车况", notice.actionLabel)

        assertEquals("上锁：未确认，可能已执行", copy.homeLine)
        assertEquals("上锁 未确认", copy.widgetLine)
        assertEquals("未确认", copy.tileLine)
        assertEquals(ControlWaitTier.UNCONFIRMED, copy.tier)
    }

    @Test
    fun `unconfirmed extra count keeps retry entry`() {
        val feedback = controlFeedback(extraCount = 2)!!
        val notice = ControlFeedbackCopy.notice(feedback)!!

        assertTrue(notice.canRetry)
        assertEquals("刷新车况", notice.actionLabel)
        assertTrue(notice.title.contains("2 条"))
    }

    private fun snapshot(
        pendingLabel: String? = null,
        pendingAtMs: Long = 0L,
        queuedLabel: String? = null,
        uncertainLabel: String? = null,
        verification: VerificationState? = null,
        controlMessage: String? = null,
        controlFailed: Boolean = false,
    ) = StatusSnapshot(
        vin = "V1",
        pendingLabel = pendingLabel,
        pendingAtMs = pendingAtMs,
        queuedLabel = queuedLabel,
        uncertainLabel = uncertainLabel,
        verification = verification,
        controlMessage = controlMessage,
        controlFailed = controlFailed,
    )
}
