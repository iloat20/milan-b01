package com.milan.b01.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.app.di.StatusMirrorControlMirror
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.MilanDatabase
import com.milan.b01.data.StatusCache
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationPhase
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 待裁决态 → 终态的完整链路：真的 SQLite + 真的 SharedPreferences 镜像。
 *
 * 这里不 mock 队列：要验证的正是"状态写进哪一行、界面标记有没有跟着撤掉"，
 * mock 掉之后这两件事都变成了自我实现。
 */
@RunWith(RobolectricTestRunner::class)
class AdjudicateUncertainCommandsUseCaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MilanDatabase
    private lateinit var queue: ControlQueue

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queue = ControlQueue(context, database)
        runBlocking { queue.clear() }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `telemetry confirmation turns a cancelled command into executed`() = runBlocking {
        val id = parkUncertain(issuedAtMs = 200L)
        // 界面此刻显示"结果确认中"。
        assertEquals("上锁", StatusMirror.peek(context)?.uncertainLabel)

        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(telemetry(atMs = 300L, locked = true), nowMs = 400L)

        assertEquals(1, report.executed)
        assertEquals(ControlQueueStatus.EXECUTED, queue.all().single().status)
        // 结案了就要把"结果确认中"撤掉，否则按钮会一直置灰。
        assertNull(StatusMirror.peek(context)?.uncertainLabel)
        assertEquals("EXECUTED", queue.all().single().status)
    }

    @Test
    fun `unchanged telemetry inside the window keeps the command uncertain`() = runBlocking {
        val id = parkUncertain(issuedAtMs = 200L)

        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(telemetry(atMs = 300L, locked = false), nowMs = 200L + 60_000L)

        assertEquals(0, report.executed)
        assertEquals(0, report.failed)
        assertEquals(1, report.remaining)
        assertEquals(ControlQueueStatus.UNCERTAIN, queue.all().single().status)
        assertEquals("上锁", StatusMirror.peek(context)?.uncertainLabel)
        assertEquals(id, queue.all().single().id)
    }

    @Test
    fun `unchanged telemetry after the window closes as failed`() = runBlocking {
        parkUncertain(issuedAtMs = 200L)

        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(telemetry(atMs = 300L, locked = false), nowMs = 200L + ADJUDICATION_WINDOW_MS)

        assertEquals(1, report.failed)
        assertEquals(ControlQueueStatus.FAILED, queue.all().single().status)
        assertNull(StatusMirror.peek(context)?.uncertainLabel)
    }

    @Test
    fun `a snapshot older than the command is not used as evidence`() = runBlocking {
        parkUncertain(issuedAtMs = 500L)

        // 快照采集于 400ms，比指令开始下发还早：它描述的是"上一条指令之后"的世界。
        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(telemetry(atMs = 400L, locked = true), nowMs = 900L)

        assertEquals(0, report.executed)
        assertEquals(ControlQueueStatus.UNCERTAIN, queue.all().single().status)
    }

    @Test
    fun `pre-existing target state cannot be attributed and closes unverified`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 200L, preState = ControlPreState.MATCH)
        queue.markRunning(id, nowMs = 200L)
        queue.markUncertain(id)
        StatusCache(context).write(telemetry(atMs = 200L), "我的 B01")
        StatusMirror.markUncertain(context, LOCK.label)

        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(telemetry(atMs = 300L, locked = true), nowMs = 200L + ADJUDICATION_WINDOW_MS)

        // 下发前就已经是“已上锁”，之后的“已上锁”证明不了是本条指令造成的。
        assertEquals(1, report.unverified)
        assertEquals(ControlQueueStatus.UNVERIFIED, queue.all().single().status)
        assertNull(StatusMirror.peek(context)?.uncertainLabel)
    }

    // ---------- 已发出、未确认 ----------

    @Test
    fun `sent unconfirmed turns executed on matching telemetry and clears the card`() = runBlocking {
        parkSent(issuedAtMs = 200L)
        assertEquals(VerificationPhase.WAITING, StatusMirror.peek(context)?.verification?.phase)

        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(telemetry(atMs = 300L, locked = true), nowMs = 400L)

        assertEquals(1, report.executed)
        assertEquals(ControlQueueStatus.EXECUTED, queue.all().single().status)
        assertNull(StatusMirror.peek(context)?.verification)
    }

    @Test
    fun `sent unconfirmed closes failed after the window and keeps the result visible`() = runBlocking {
        parkSent(issuedAtMs = 200L)

        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(
                telemetry(atMs = 300L, locked = false),
                nowMs = 200L + ADJUDICATION_WINDOW_MS,
            )

        assertEquals(1, report.failed)
        assertEquals(ControlQueueStatus.FAILED, queue.all().single().status)
        assertEquals(VerificationPhase.FAILED, StatusMirror.peek(context)?.verification?.phase)
    }

    @Test
    fun `unobservable sent command closes unverified`() = runBlocking {
        parkSent(issuedAtMs = 200L, command = FIND)

        val report = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
            .execute(
                telemetry(atMs = 300L),
                nowMs = 200L + ADJUDICATION_WINDOW_MS,
            )

        assertEquals(1, report.unverified)
        assertEquals(ControlQueueStatus.UNVERIFIED, queue.all().single().status)
        assertEquals(VerificationPhase.UNVERIFIED, StatusMirror.peek(context)?.verification?.phase)
    }

    /** 造一条"已发出、车辆没回执"的行，并把镜像切到"待车辆确认"。 */
    private suspend fun parkSent(issuedAtMs: Long, command: ControlCommand = LOCK): Long {
        val id = queue.enqueue(
            command,
            VIN,
            nowMs = issuedAtMs,
            // 下发前明确“未上锁”，之后的“已上锁”才能归因给这条指令。
            preState = ControlPreState.MISMATCH,
        )
        queue.markRunning(id, nowMs = issuedAtMs)
        queue.markSentUnconfirmed(id)
        StatusCache(context).write(telemetry(atMs = issuedAtMs), "我的 B01")
        StatusMirror.markSentUnconfirmed(context, command.label, UnconfirmedReason.NO_CONFIRMATION)
        return id
    }

    /** 造一条"开始下发后进程被杀"的行，并把镜像切到"结果确认中"。 */
    private suspend fun parkUncertain(issuedAtMs: Long): Long {
        val id = queue.enqueue(
            LOCK,
            VIN,
            nowMs = issuedAtMs,
            preState = ControlPreState.MISMATCH,
        )
        queue.markRunning(id, nowMs = issuedAtMs)
        queue.markUncertain(id)
        // peek() 在没有快照时返回 null，先写一份正常车况让镜像成立。
        StatusCache(context).write(telemetry(atMs = issuedAtMs), "我的 B01")
        StatusMirror.markUncertain(context, LOCK.label)
        return id
    }

    private fun telemetry(
        atMs: Long,
        locked: Boolean? = null,
        chargeState: Int? = null,
        signals: Map<String, String> = emptyMap(),
    ) = VehicleStatus(
        vin = VIN,
        capturedAtMs = atMs,
        soc = 55.0,
        rangeKm = 300.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = locked,
        chargeState = chargeState,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = listOf(null, null, null, null),
        latitude = null,
        longitude = null,
        signals = signals,
    )

    private companion object {
        const val VIN = "LPAB1234567890626"
        val LOCK = ControlCommands.byLabel("上锁")!!
        val FIND = ControlCommands.byLabel("鸣笛寻车")!!
    }
}
