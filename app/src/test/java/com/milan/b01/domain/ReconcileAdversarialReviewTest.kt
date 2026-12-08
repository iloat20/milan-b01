package com.milan.b01.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.app.di.StatusMirrorControlMirror
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlStageConsistency
import com.milan.b01.data.MilanDatabase
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.VerificationPhase
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 独立验收复核用（第二轮）：针对 P1 修复后的 Reconcile 做对抗验证。
 *
 * 覆盖：
 * 1. 每个活动状态（PENDING/RUNNING/UNCERTAIN/SENT_UNCONFIRMED）下，同 id 残留上一相位 → 必须重建；
 * 2. 每个活动状态下槽位整体缺失 → 必须重建；
 * 3. 终态行残留 in-flight 槽位 → 必须被清；
 * 4. DB 与镜像确实同阶段时，不得重复重建（否则会刷新相位时间戳、续 TTL）；
 * 5. 重建锚点用行内 startedAtMs，而不是 Reconcile 时刻的墙钟。
 *
 * 与 [ControlInterruptConsistencyTest] 一样是 JVM 内存态，不模拟真杀进程 / 落盘断电 / 多进程并发。
 */
@RunWith(RobolectricTestRunner::class)
class ReconcileAdversarialReviewTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MilanDatabase
    private lateinit var queue: ControlQueue
    private lateinit var session: SessionRepository
    private lateinit var reconcile: ReconcileControlPhasesUseCase

    private object MemoryCipher : StringCipher {
        override fun encrypt(plain: String): String = "memory:$plain"
        override fun decrypt(stored: String): String = stored.removePrefix("memory:")
    }

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queue = ControlQueue(context, database)
        queue.clear()
        session = SessionRepository(context, MemoryCipher)
        session.clear()
        session.save("13800000000", oldAuth(), gatewayAuth())
        session.selectVehicle(VIN, "B01", "我的 B01")
        reconcile = ReconcileControlPhasesUseCase(
            mirror = StatusMirrorControlMirror(context),
            queue = queue,
            session = session,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `same-id stale previous phase is rebuilt for every active status`() = runBlocking {
        for (status in listOf(
            ControlQueueStatus.PENDING,
            ControlQueueStatus.RUNNING,
            ControlQueueStatus.UNCERTAIN,
            ControlQueueStatus.SENT_UNCONFIRMED,
        )) {
            resetMirror()
            val id = seedRow(status)

            // 注入同 id 的上一相位槽位（进程在 DB 提交与镜像写入之间被杀后的残留形态）。
            when (status) {
                ControlQueueStatus.PENDING ->
                    StatusMirror.beginControl(context, LABEL, VIN, id)

                ControlQueueStatus.RUNNING ->
                    StatusMirror.queueControl(context, LABEL, VIN, 60_000L, id)

                ControlQueueStatus.UNCERTAIN ->
                    StatusMirror.beginControl(context, LABEL, VIN, id)

                ControlQueueStatus.SENT_UNCONFIRMED ->
                    StatusMirror.beginControl(context, LABEL, VIN, id)

                else -> Unit
            }

            val result = reconcile.execute()
            val row = queue.find(id)!!
            val snapshot = StatusMirror.peek(context)!!

            assertEquals("[$status] 同 id 旧相位必须被重建", ReconcileResult.REBUILT, result)
            assertNull(
                "[$status] 重建后应同阶段：${ControlStageConsistency.mismatch(row, snapshot)}",
                ControlStageConsistency.mismatch(row, snapshot),
            )
            assertTrue("[$status] 应有对应槽位", hasSlot(status, snapshot))
        }
    }

    @Test
    fun `missing slot is rebuilt for every active status`() = runBlocking {
        for (status in listOf(
            ControlQueueStatus.PENDING,
            ControlQueueStatus.RUNNING,
            ControlQueueStatus.UNCERTAIN,
            ControlQueueStatus.SENT_UNCONFIRMED,
        )) {
            resetMirror()
            val id = seedRow(status)
            // 镜像槽位整体缺失：DB 已写、镜像未写。
            resetMirror()

            val result = reconcile.execute()
            val row = queue.find(id)!!
            val snapshot = StatusMirror.peek(context)!!

            assertEquals("[$status] 槽位缺失必须被重建", ReconcileResult.REBUILT, result)
            assertNull("[$status] 重建后应同阶段", ControlStageConsistency.mismatch(row, snapshot))
            assertTrue("[$status] 重建后应有对应槽位", hasSlot(status, snapshot))
        }
    }

    @Test
    fun `stale running slot is cleared when rebuilt back to queued`() = runBlocking {
        resetMirror()
        val id = seedRow(ControlQueueStatus.PENDING)
        // 镜像停在执行中槽（begin 会清掉 queued），DB 行仍是 PENDING；Reconcile 应重建回排队相位并清掉旧 running 槽。
        StatusMirror.beginControl(context, LABEL, VIN, id)

        reconcile.execute()

        val snapshot = StatusMirror.peek(context)!!
        val row = queue.find(id)!!
        assertNull("重建回排队相位后旧 running 槽应被清掉", snapshot.pendingLabel)
        assertNull(ControlStageConsistency.mismatch(row, snapshot))
    }

    @Test
    fun `terminal row residual in-flight slot is cleared`() = runBlocking {
        resetMirror()
        val id = seedRow(ControlQueueStatus.FAILED)
        StatusMirror.beginControl(context, LABEL, VIN, id)

        reconcile.execute()

        val snapshot = StatusMirror.peek(context)!!
        assertNull(snapshot.pendingLabel)
        assertNull(snapshot.queuedLabel)
        assertNull(snapshot.uncertainLabel)
        assertNull(snapshot.verification)
    }

    @Test
    fun `already consistent row is not rebuilt and keeps its timestamps`() = runBlocking {
        resetMirror()
        val id = seedRow(ControlQueueStatus.RUNNING)
        val startedAtMs = queue.find(id)!!.startedAtMs!!
        StatusMirror.beginControl(context, LABEL, VIN, id, issuedAtMs = startedAtMs)

        val before = StatusMirror.peek(context)!!
        val result = reconcile.execute()
        val after = StatusMirror.peek(context)!!

        assertEquals("同阶段不应重复重建", ReconcileResult.NONE, result)
        assertEquals(before.pendingAtMs, after.pendingAtMs)
        assertEquals(before.controlEffectAtMs, after.controlEffectAtMs)
    }

    @Test
    fun `rebuild anchor uses row startedAtMs instead of wall clock`() = runBlocking {
        resetMirror()
        val id = seedRow(ControlQueueStatus.RUNNING)
        val anchor = queue.find(id)!!.startedAtMs!!
        resetMirror()

        reconcile.execute()

        val effectAt = StatusMirror.activeEffectAt(context, VIN)
        assertEquals("重建 effect 锚点必须是行内 startedAtMs", anchor, effectAt)
    }

    private suspend fun seedRow(status: String): Long {
        val id = queue.enqueue(ControlCommands.byLabel(LABEL)!!, VIN, sessionEpoch = 1L)
        when (status) {
            ControlQueueStatus.RUNNING -> queue.markRunning(id)

            ControlQueueStatus.UNCERTAIN -> {
                queue.markRunning(id)
                queue.markUncertain(id)
            }

            ControlQueueStatus.SENT_UNCONFIRMED -> {
                queue.markRunning(id)
                queue.markSentUnconfirmed(id)
            }

            ControlQueueStatus.FAILED -> queue.markFinished(id, ControlQueueStatus.FAILED)

            else -> Unit
        }
        return id
    }

    private fun resetMirror() {
        StatusMirror.clear(context)
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true))
    }

    private fun hasSlot(status: String, snapshot: StatusSnapshot): Boolean = when (status) {
        ControlQueueStatus.PENDING -> snapshot.queuedLabel != null
        ControlQueueStatus.RUNNING -> snapshot.pendingLabel != null
        ControlQueueStatus.UNCERTAIN -> snapshot.uncertainLabel != null
        ControlQueueStatus.SENT_UNCONFIRMED -> snapshot.verification?.phase == VerificationPhase.WAITING
        else -> false
    }

    private fun oldAuth() = OldAuth(
        accountId = "account-A",
        token = "T".repeat(64),
        refreshToken = "refresh-old",
        tokenExpired = "3600",
        tokenObtainedAtMs = 1_700_000_000_000L,
    )

    private fun gatewayAuth() = GatewayAuth(
        accountId = "account-A",
        accessToken = "access-token",
        refreshToken = "gateway-refresh",
        signKey = ByteArray(32) { it.toByte() },
        expiresAtMs = 1_700_003_600_000L,
    )

    private companion object {
        const val VIN = "TESTVIN0000000001"
        const val LABEL = "解锁"
    }
}
