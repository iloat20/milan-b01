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
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * W1：对账只按 DB 活动行**重建**相位，不做增量累加；重建结果必须与正常路径写出的
 * 展示相位等价。用真 SQLite + 真镜像验证：每种活动行状态重建后，镜像槽位与行状态同阶段。
 */
@RunWith(RobolectricTestRunner::class)
class ReconcileControlPhasesUseCaseTest {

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
        StatusMirror.clear(context)
        // peek 需要一帧已写入的车况；否则镜像整体为 null，验证不到重建出的相位槽位。
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true))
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
    fun `rebuild pending row produces the queued phase`() = runBlocking {
        val id = seedRow(ControlQueueStatus.PENDING)

        reconcile.execute()

        val snapshot = StatusMirror.peek(context)!!
        assertNull(snapshot.pendingLabel)
        assertEquals(ControlCommands.byLabel("解锁")!!.label, snapshot.queuedLabel)
        assertNull(ControlStageConsistency.mismatch(queue.find(id), snapshot))
    }

    @Test
    fun `rebuild running row produces the in-flight phase`() = runBlocking {
        val id = seedRow(ControlQueueStatus.RUNNING)

        reconcile.execute()

        val snapshot = StatusMirror.peek(context)!!
        assertEquals("解锁", snapshot.pendingLabel)
        assertNull(ControlStageConsistency.mismatch(queue.find(id), snapshot))
    }

    @Test
    fun `rebuild uncertain row produces the uncertain phase`() = runBlocking {
        val id = seedRow(ControlQueueStatus.UNCERTAIN)

        reconcile.execute()

        val snapshot = StatusMirror.peek(context)!!
        assertEquals("解锁", snapshot.uncertainLabel)
        assertNull(ControlStageConsistency.mismatch(queue.find(id), snapshot))
    }

    @Test
    fun `rebuild sent-unconfirmed row produces waiting verification phase`() = runBlocking {
        val id = seedRow(ControlQueueStatus.SENT_UNCONFIRMED)

        reconcile.execute()

        val snapshot = StatusMirror.peek(context)!!
        assertEquals(ControlCommands.byLabel("解锁")!!.label, snapshot.verification?.label)
        assertEquals(com.milan.b01.data.VerificationPhase.WAITING, snapshot.verification?.phase)
        assertNull(ControlStageConsistency.mismatch(queue.find(id), snapshot))
    }

    @Test
    fun `no active row clears orphan transient phase`() = runBlocking {
        // 镜像里残留一条没有 DB 行支撑的执行中相位。
        StatusMirror.beginControl(context, "解锁", VIN)

        reconcile.execute()

        val snapshot = StatusMirror.peek(context)
        assertNull(snapshot?.pendingLabel)
        assertNull(snapshot?.queuedLabel)
        assertNull(snapshot?.uncertainLabel)
    }

    @Test
    fun `orphan waiting verification is cleared when no row awaits adjudication`() = runBlocking {
        // 行已经没了（登出清库 / 手动清表），待确认记录还在 TTL 内。
        StatusMirror.markSentUnconfirmed(
            context,
            "上锁",
            UnconfirmedReason.NO_CONFIRMATION,
            VIN,
        )
        val gate = ControlPreflight(StatusMirrorControlMirror(context)) { 0 }
        assertNotNull("孤儿待确认会挡住所有新指令", gate.mirrorBlockReason())

        reconcile.execute()

        assertNull(StatusMirror.peek(context)?.verification)
        assertNull(gate.mirrorBlockReason())
    }

    private suspend fun seedRow(status: String): Long {
        val command = ControlCommands.byLabel("解锁")!!
        val id = queue.enqueue(command, VIN, sessionEpoch = 1L)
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

            else -> Unit
        }
        return id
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
    }
}
