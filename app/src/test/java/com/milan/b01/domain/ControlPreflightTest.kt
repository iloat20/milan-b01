package com.milan.b01.domain

import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 控车前检的纯 JVM 用例：不碰 Context、不建 SQLite、不需要 Robolectric。
 *
 * 这正是抽 [ControlPreflight] 的目的——规则本来就与 Android 无关，
 * 只有"谁来提供快照"和"谁去数队列行"才需要被替换。
 */
class ControlPreflightTest {

    @Test
    fun `正在执行的指令挡住下一条`() {
        val preflight = ControlPreflight(FakeMirror(StatusSnapshot(pendingLabel = "上锁")), { 0 })

        assertEquals("上锁 正在执行，请稍候", preflight.mirrorBlockReason())
    }

    @Test
    fun `已发出的指令等待确认时全部置灰`() {
        val snapshot = StatusSnapshot(
            verification = VerificationState("开空调", VerificationPhase.WAITING),
        )
        val preflight = ControlPreflight(FakeMirror(snapshot), { 0 })

        assertEquals("开空调 待车辆确认，请稍候", preflight.mirrorBlockReason())
    }

    @Test
    fun `还有别的待确认指令时不允许再下发`() {
        val preflight = ControlPreflight(FakeMirror(StatusSnapshot(verificationExtraCount = 1)), { 0 })

        assertEquals("还有待确认的控车指令，请先刷新车况", preflight.mirrorBlockReason())
    }

    @Test
    fun `镜像干净时队列行仍然可以否决`() = runBlocking {
        val preflight = ControlPreflight(FakeMirror(null), { 1 })

        assertEquals(
            "已有控车指令在队列或执行中，请稍候",
            preflight.queueBlockedReason("LPAB1234567890626"),
        )
    }

    @Test
    fun `镜像与队列都干净时放行`() = runBlocking {
        val preflight = ControlPreflight(FakeMirror(StatusSnapshot()), { 0 })

        assertNull(preflight.mirrorBlockReason())
        assertNull(preflight.queueBlockedReason("LPAB1234567890626"))
    }

    /** 只实现判定会读到的东西；写操作在纯规则测试里没有意义。 */
    private class FakeMirror(private val snapshot: StatusSnapshot?) : ControlMirror {
        override fun peek(): StatusSnapshot? = snapshot
        override fun peekObserved(): StatusSnapshot? = snapshot
        override fun activeEffect(vin: String?): String? = null
        override fun queue(label: String, vin: String, ttlMs: Long, pendingId: Long?) = Unit
        override fun preview(label: String, vin: String, pendingId: Long?) = Unit
        override fun begin(label: String, vin: String, pendingId: Long?, issuedAtMs: Long) = Unit
        override fun finish(message: String?, vin: String, failed: Boolean, pendingId: Long?) = Unit
        override fun noteSuccess(label: String, vin: String, pendingId: Long?) = Unit
        override fun markUncertain(label: String, vin: String, pendingId: Long?) = Unit
        override fun markSentUnconfirmed(
            label: String,
            reason: UnconfirmedReason,
            vin: String,
            pendingId: Long?,
            issuedAtMs: Long,
        ) = Unit
        override fun markVerificationResult(label: String, phase: VerificationPhase, vin: String) = Unit
        override fun resolveUncertain(vin: String) = Unit
        override fun clearVerification(label: String?, vin: String) = Unit
        override fun clearTransient(vin: String, reason: String) = Unit
    }
}
