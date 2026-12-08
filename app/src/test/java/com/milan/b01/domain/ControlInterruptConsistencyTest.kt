package com.milan.b01.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.app.di.StatusMirrorControlMirror
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlStageConsistency
import com.milan.b01.data.MilanDatabase
import com.milan.b01.data.PendingControlCommand
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

/**
 * 独立验收用：随机中断一致性验证。
 *
 * JVM/Robolectric 下无法真杀进程，模拟方式：
 * 1. 先把 DB 行推进到目标阶段；
 * 2. 在「DB 已写、镜像未写 / 写错 / 残留上一指令相位」之间任选一种中断残留；
 * 3. 走下一次启动的 Reconcile 重建；
 * 4. 断言重建后 DB 行状态与镜像相位同阶段（[ControlStageConsistency.mismatch] 为 null），
 *    且不出现「DB 在途但镜像无槽位（按钮置灰、文案消失）」这类矛盾。
 *
 * 局限（详见验收报告）：这是 JVM 内存态 + Room 内存库 + Robolectric SharedPreferences，
 * 不模拟真机进程被强杀、SharedPreferences 落盘中途断电、多进程/Glance 进程并发写入。
 */
@RunWith(RobolectricTestRunner::class)
class ControlInterruptConsistencyTest {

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

    /**
     * 200 轮随机中断残留重建一致性：覆盖镜像干净 / 槽位缺失 / 他指令他 id 残留 /
     * **同一行 id 残留上一相位**（进程在 DB 提交与镜像写入之间被杀）。
     * Reconcile 必须把相位重建到与 DB 行状态同阶段；不允许把失败标成 known defect。
     */
    @Test
    fun `rebuild keeps DB row and mirror phase consistent across 200 interrupted rounds`() = runBlocking {
        val issues = runRounds(
            rounds = 200,
            random = Random(SEED),
            corruptions = listOf(
                Corruption.CLEAN_MIRROR,
                Corruption.MISSING_SLOT,
                Corruption.STALE_OTHER_LABEL,
                Corruption.STALE_PREVIOUS_PHASE,
            ),
        )
        println("interruption rounds=200 issues=${issues.size} sample=${issues.take(5)}")
        assertNull("200 轮中断残留重建后仍不一致：${issues.take(10)}", issues.firstOrNull())
    }

    private suspend fun runRounds(
        rounds: Int,
        random: Random,
        corruptions: List<Corruption>,
    ): List<String> {
        val stages = listOf(Stage.QUEUED, Stage.RUNNING, Stage.UNCERTAIN, Stage.SENT, Stage.TERMINAL)
        val issues = mutableListOf<String>()
        val counts = mutableMapOf<String, Int>()

        repeat(rounds) { round ->
            val stage = stages[random.nextInt(stages.size)]
            val corruption = corruptions[random.nextInt(corruptions.size)]
            val key = "$stage/$corruption"
            counts[key] = (counts[key] ?: 0) + 1

            queue.clear()
            mirrorClean()

            val row = seedRow(stage, random)
            applyCorruption(corruption, rowId = row.id, random = random)

            reconcile.execute()

            val refreshed = queue.find(row.id)!!
            val snapshot = StatusMirror.peek(context)!!
            val mismatch = ControlStageConsistency.mismatch(refreshed, snapshot)
            val phase =
                "pending=${snapshot.pendingLabel} queued=${snapshot.queuedLabel} " +
                    "uncertain=${snapshot.uncertainLabel} verify=${snapshot.verification?.phase} " +
                    "activeId=${snapshot.activeControlId}"
            val problems = mutableListOf<String>()
            if (mismatch != null) problems += mismatch
            val active = ControlQueueStatus.TERMINAL.contains(refreshed.status).not()
            if (active && !hasSlot(refreshed.status, snapshot)) {
                problems += "DB 在途但镜像无槽位（按钮置灰、文案消失）"
            }
            val transient = snapshot.pendingLabel != null || snapshot.queuedLabel != null ||
                snapshot.uncertainLabel != null || snapshot.verification != null
            if (!active && transient) problems += "终态行残留在途槽位"

            if (problems.isNotEmpty()) {
                issues += "round=$round $key status=${refreshed.status} | $phase | ${problems.joinToString("; ")}"
            }
        }

        println("interruption rounds=$rounds counts=$counts issues=${issues.size}")
        return issues
    }

    private enum class Stage { QUEUED, RUNNING, UNCERTAIN, SENT, TERMINAL }

    private enum class Corruption { CLEAN_MIRROR, MISSING_SLOT, STALE_OTHER_LABEL, STALE_PREVIOUS_PHASE }

    private suspend fun seedRow(stage: Stage, random: Random): PendingControlCommand {
        val command = ControlCommands.byLabel("解锁")!!
        val id = queue.enqueue(command, VIN, sessionEpoch = 1L)
        when (stage) {
            Stage.QUEUED -> Unit

            Stage.RUNNING -> queue.markRunning(id)

            Stage.UNCERTAIN -> {
                queue.markRunning(id)
                queue.markUncertain(id)
            }

            Stage.SENT -> {
                queue.markRunning(id)
                queue.markSentUnconfirmed(id)
            }

            Stage.TERMINAL -> {
                queue.markRunning(id)
                queue.markFinished(id, randomTerminal(random))
            }
        }
        return queue.find(id)!!
    }

    private fun applyCorruption(corruption: Corruption, rowId: Long, random: Random) {
        when (corruption) {
            Corruption.CLEAN_MIRROR -> Unit

            // 镜像无残留，正常路径已写好的槽位被清掉前的干净态
            // 独立注入“写过又被清掉”：先落一份在途槽位，再走孤儿清理把槽位与 activeId 一起抹掉。
            // 与空镜基线的区别是 activeId 归零后，重建必须从 DB 行把 id 重新钉回去；
            // 只跑空镜基线时这一步永远由 queue()/begin() 的首次写入顺带完成，测不到。
            Corruption.MISSING_SLOT -> {
                staleSlot(random, rowId, otherLabel = false)
                StatusMirror.clearTransient(context, VIN, "test:missing-slot")
            }

            Corruption.STALE_OTHER_LABEL -> staleSlot(random, rowId, otherLabel = true)

            Corruption.STALE_PREVIOUS_PHASE -> staleSlot(random, rowId, otherLabel = false)
        }
    }

    private fun staleSlot(random: Random, rowId: Long, otherLabel: Boolean) {
        val label = if (otherLabel) "上锁" else "解锁"
        val staleId = if (otherLabel) rowId + 1000L else rowId
        when (random.nextInt(3)) {
            0 -> StatusMirror.beginControl(context, label, VIN, staleId)
            1 -> StatusMirror.queueControl(context, label, VIN, 60_000L, staleId)
            else -> StatusMirror.markUncertain(context, label, VIN, staleId)
        }
    }

    private fun mirrorClean() {
        StatusMirror.clear(context)
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true))
    }

    private fun hasSlot(status: String, snapshot: StatusSnapshot): Boolean = when (status) {
        ControlQueueStatus.PENDING -> snapshot.queuedLabel != null
        ControlQueueStatus.RUNNING -> snapshot.pendingLabel != null
        ControlQueueStatus.UNCERTAIN -> snapshot.uncertainLabel != null
        ControlQueueStatus.SENT_UNCONFIRMED -> snapshot.verification != null
        else -> false
    }

    private fun randomTerminal(random: Random): String = listOf(
        ControlQueueStatus.SUCCEEDED,
        ControlQueueStatus.EXECUTED,
        ControlQueueStatus.FAILED,
        ControlQueueStatus.UNVERIFIED,
        ControlQueueStatus.CANCELLED,
        ControlQueueStatus.EXPIRED,
    ).random(random)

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
        const val SEED = 20261207L
        const val VIN = "TESTVIN0000000001"
    }
}
