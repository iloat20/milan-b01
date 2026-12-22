package com.milan.b01.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.app.di.StatusMirrorControlMirror
import com.milan.b01.data.ConfirmationSource
import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.MilanDatabase
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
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
 * 终态收尾的会话边界：旧会话的回执/失败**必须**撤掉镜像里的"执行中"和乐观状态。
 *
 * 用真 SQLite + 真 SharedPreferences 镜像：要验证的正是"队列行结案了，界面标记有没有一起清"。
 * 漏清的后果不是一条脏文案，而是同账号重登后（VIN 不变）preflight 把按钮挡到 TTL 结束。
 */
@RunWith(RobolectricTestRunner::class)
class ControlCompletionUseCaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MilanDatabase
    private lateinit var queue: ControlQueue
    private lateinit var completion: ControlCompletionUseCase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queue = ControlQueue(context, database)
        completion = ControlCompletionUseCase(
            queue = queue,
            mirror = StatusMirrorControlMirror(context),
            events = null,
        )
        runBlocking { queue.clear() }
        StatusMirror.clear(context)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `rejected command from an old session clears the in-flight phase`() = runBlocking {
        val command = ControlCommands.byLabel("解锁")!!
        val id = startInFlight(command)

        val result = completion.handleException(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            // 业务码非 0/1 → 车辆拒绝，走"确定失败"分支（不是可能已送达）。
            error = ApiException(
                message = "解锁失败(2): 车辆状态不允许",
                stage = "control",
                businessCode = "2",
            ),
            issuedAtMs = 1L,
            allowed = false,
        )

        assertEquals(ControlQueueStatus.FAILED, queue.find(id)?.status)
        assertEquals(ControlCompletionResult.WorkAction.FAILURE, result.workAction)
        // 旧会话的结果不能弹到新会话，但"执行中/未上锁"必须一起撤掉。
        assertNull(StatusMirror.peek(context)?.pendingLabel)
        assertNull(StatusMirror.peek(context)?.controlMessage)
        assertNull(StatusMirror.activeEffect(context, VIN))
    }

    @Test
    fun `expired queue row from an old session also clears the in-flight phase`() = runBlocking {
        val command = ControlCommands.byLabel("上锁")!!
        val id = startInFlight(command)
        // 模拟队列行已被另一条路径判定过期（未下发），回执此时才迟到。
        queue.markFinished(id, ControlQueueStatus.EXPIRED)

        completion.handleReceipt(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            receipt = ControlReceipt.Failed(
                ControlFailure(
                    kind = ControlFailureKind.NOT_DELIVERED,
                    userMessage = "网络不可用，「${command.label}」没有发出。",
                ),
            ),
            issuedAtMs = 1L,
            allowed = false,
        )

        assertNull(StatusMirror.peek(context)?.pendingLabel)
        assertNull(StatusMirror.activeEffect(context, VIN))
    }

    @Test
    fun `late cancellation cannot rewrite a confirmed terminal row`() = runBlocking {
        val command = ControlCommands.byLabel("上锁")!!
        val id = startInFlight(command)
        // Worker 已拿到网关确认并落 SUCCEEDED；此时外层 CancellationException 才到达。
        queue.markFinished(id, ControlQueueStatus.SUCCEEDED)

        completion.handleCancellation(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            issuedAtMs = 1L,
            allowed = true,
        )

        // 条件 UPDATE 必须拒绝从终态迁入 UNCERTAIN；否则事件账本也会被改成
        // UNCONFIRMED，用户看到“可能没执行”，实际平台已确认成功。
        assertEquals(ControlQueueStatus.SUCCEEDED, queue.find(id)?.status)
        assertNull(StatusMirror.peek(context)?.pendingLabel)
        assertNull(StatusMirror.peek(context)?.controlMessage)
    }

    @Test
    fun `late failure cannot rewrite a confirmed terminal row`() = runBlocking {
        val command = ControlCommands.byLabel("上锁")!!
        val id = startInFlight(command)
        queue.markFinished(id, ControlQueueStatus.SUCCEEDED)

        val result = completion.handleException(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            error = ApiException(
                message = "上锁失败(2): 车辆状态不允许",
                stage = "control",
                businessCode = "2",
            ),
            issuedAtMs = 1L,
            allowed = true,
        )

        assertTrue("重复/迟到失败不能覆盖已确认成功", result is ControlCompletionResult.Ignored)
        assertEquals(ControlQueueStatus.SUCCEEDED, queue.find(id)?.status)
    }

    @Test
    fun `retry exhausted path cannot rewrite an executed row`() = runBlocking {
        val command = ControlCommands.byLabel("上锁")!!
        val id = startInFlight(command)
        queue.markFinished(id, ControlQueueStatus.EXECUTED)

        val result = completion.handleReceipt(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            receipt = ControlReceipt.Failed(
                ControlFailure(
                    kind = ControlFailureKind.NOT_DELIVERED,
                    userMessage = "网络不可用，「${command.label}」没有发出。",
                ),
            ),
            issuedAtMs = 1L,
            allowed = true,
        )

        assertTrue("重试耗尽路径不能把已执行行改成失败", result is ControlCompletionResult.Ignored)
        assertEquals(ControlQueueStatus.EXECUTED, queue.find(id)?.status)
    }

    @Test
    fun `late gateway confirmation corrects a failed row`() = runBlocking {
        val command = ControlCommands.byLabel("上锁")!!
        val id = startInFlight(command)
        // 重试耗尽/重复失败先把它写成 FAILED；随后网关的明确成功回执才到。
        queue.markFinished(id, ControlQueueStatus.FAILED)

        val result = completion.handleReceipt(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            receipt = ControlReceipt.Confirmed(
                msgId = "msg-1",
                state = "已完成",
                source = ConfirmationSource.GATEWAY,
            ),
            issuedAtMs = 1L,
            allowed = true,
        )

        assertEquals(ControlCompletionResult.Confirmed, result)
        assertEquals(
            "迟到确认必须纠正队列行，不能只改事件账本",
            ControlQueueStatus.SUCCEEDED,
            queue.find(id)?.status,
        )
        assertNull(StatusMirror.peek(context)?.pendingLabel)
    }

    @Test
    fun `late confirmation cannot revive a cancelled row`() = runBlocking {
        val command = ControlCommands.byLabel("解锁")!!
        val id = startInFlight(command)
        queue.markFinished(id, ControlQueueStatus.CANCELLED)

        val result = completion.handleReceipt(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            receipt = ControlReceipt.Confirmed(
                msgId = "msg-2",
                state = "已完成",
                source = ConfirmationSource.GATEWAY,
            ),
            issuedAtMs = 1L,
            allowed = true,
        )

        assertTrue("已取消代表从未允许下发，不能被迟到回执翻案", result is ControlCompletionResult.Ignored)
        assertEquals(ControlQueueStatus.CANCELLED, queue.find(id)?.status)
        assertNull("迟到回执被忽略时仍要撤掉本条的执行中相位", StatusMirror.peek(context)?.pendingLabel)
    }

    @Test
    fun `confirmed success settles phase and keeps the target effect`() = runBlocking {
        val command = ControlCommands.byLabel("上锁")!!
        val id = startInFlight(command)

        val result = completion.handleReceipt(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            receipt = ControlReceipt.Confirmed(
                msgId = "msg-9",
                state = "已完成",
                source = ConfirmationSource.GATEWAY,
            ),
            issuedAtMs = System.currentTimeMillis(),
            allowed = true,
        )

        assertEquals(ControlCompletionResult.Confirmed, result)
        assertEquals(ControlQueueStatus.SUCCEEDED, queue.find(id)?.status)
        assertNull(StatusMirror.peek(context)?.pendingLabel)
        assertEquals("上锁", StatusMirror.activeEffect(context, VIN))
        // W2：终态行与镜像相位同阶段，没有残留在途槽位。
        assertNull(
            com.milan.b01.data.ControlStageConsistency.mismatch(
                queue.find(id),
                StatusMirror.peek(context),
            ),
        )
    }

    @Test
    fun `old-session accepted-unconfirmed receipt cancels the row and records no unconfirmed event`() = runBlocking {
        val command = ControlCommands.byLabel("上锁")!!
        val id = startInFlight(command)
        val events = ControlEventStore(context, database)
        val localCompletion = ControlCompletionUseCase(
            queue = queue,
            mirror = StatusMirrorControlMirror(context),
            events = events,
        )

        val result = localCompletion.handleReceipt(
            pendingId = id,
            vehicleId = VIN,
            label = command.label,
            command = command,
            receipt = ControlReceipt.AcceptedUnconfirmed(
                msgId = null,
                reason = UnconfirmedReason.NO_CONFIRMATION,
            ),
            issuedAtMs = 1L,
            allowed = false,
        )

        assertEquals(ControlQueueStatus.CANCELLED, queue.find(id)?.status)
        assertEquals("旧会话行不留在活动集合", 0, queue.activeCount(VIN))
        assertEquals("旧会话行不进待裁决集合", 0, queue.awaitingAdjudicationCount(VIN))
        assertTrue(
            "旧会话回执不能写 UNCONFIRMED 事件",
            events.since(VIN, 0L).none { it.outcome == ControlEventOutcome.UNCONFIRMED },
        )
        assertNull(StatusMirror.peek(context)?.pendingLabel)
        assertNull(StatusMirror.activeEffect(context, VIN))
        assertEquals(ControlCompletionResult.WorkAction.SUCCESS, result.workAction)
    }

    /** 写入一帧"正在执行"的展示状态，并返回队列行 id。 */
    private suspend fun startInFlight(command: ControlCommand): Long {
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true))
        val id = queue.enqueue(command, VIN, sessionEpoch = 1L)
        queue.markRunning(id)
        StatusMirror.beginControl(context, command.label, VIN)
        StatusMirror.previewControl(context, command.label, VIN)
        return id
    }

    private companion object {
        const val VIN = "TESTVIN0000000001"
    }
}
