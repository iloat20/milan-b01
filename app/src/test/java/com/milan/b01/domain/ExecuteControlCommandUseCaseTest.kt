package com.milan.b01.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.app.di.StatusMirrorControlMirror
import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.ConfirmationSource
import com.milan.b01.data.MilanDatabase
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleCapabilities
import com.milan.b01.data.VehicleCapabilityStore
import com.milan.b01.data.VehicleRepository
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationPhase
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 首页交互路径的回执分支。
 *
 * 关键回归：假发送端返回 [ControlReceipt.AcceptedUnconfirmed] 时，
 * 队列不得出现 SUCCEEDED，镜像不得出现乐观状态，界面结果是"待确认"。
 */
@RunWith(RobolectricTestRunner::class)
class ExecuteControlCommandUseCaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MilanDatabase
    private lateinit var queue: ControlQueue
    private lateinit var session: SessionRepository
    private lateinit var capabilities: VehicleCapabilityStore
    private lateinit var useCase: ExecuteControlCommandUseCase
    private lateinit var admissionQueue: SerialQueue
    private var nextReceipt: ControlReceipt =
        ControlReceipt.AcceptedUnconfirmed(null, UnconfirmedReason.NO_CONFIRMATION)
    private var nextError: Exception? = null
    private var senderStarted: CompletableDeferred<Unit>? = null
    private var senderGate: CompletableDeferred<Unit>? = null
    private var senderCalls = 0

    private object MemoryCipher : StringCipher {
        override fun encrypt(plain: String): String = "memory:$plain"
        override fun decrypt(stored: String): String = stored.removePrefix("memory:")
    }

    @Before
    fun setUp() {
        runBlocking {
            senderCalls = 0
            database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            queue = ControlQueue(context, database)
            queue.clear()
            session = SessionRepository(context, MemoryCipher)
            session.clear()
            capabilities = VehicleCapabilityStore(context)
            capabilities.clear()
            admissionQueue = SerialQueue("test-admission")
            useCase = buildUseCase(admissionQueue)
            // peek() 需要一份已写入的车况；否则镜像整体为 null，验证不了待确认标记。
            StatusCache(context).write(telemetry(), "我的 B01")
        }
    }

    private fun buildUseCase(
        admissionQueue: SerialQueue,
        sendQueue: SerialQueue = SerialQueue("control-send"),
    ): ExecuteControlCommandUseCase =
        ExecuteControlCommandUseCase(
            mirror = StatusMirrorControlMirror(context),
            session = session,
            vehicles = VehicleRepository(session),
            opPassword = OpPasswordStore(context, MemoryCipher),
            queue = queue,
            admissionQueue = admissionQueue,
            sendQueue = sendQueue,
            backgroundTasks = object : BackgroundTasks {
                override fun enqueueControl(pendingId: Long, label: String) = Unit
                override fun cancelAllControl() = Unit
                override fun cancelStatusRefresh() = Unit
                override fun refreshStatusNow() = Unit
                override fun refreshStatusSoon(delayMs: Long) = Unit
                override fun applyStatusSchedule() = Unit
            },
            sender = ControlSender { _, _, _, _ ->
                senderCalls++
                senderStarted?.complete(Unit)
                senderGate?.await()
                nextError?.let { throw it }
                nextReceipt
            },
            // Robolectric 里 Glance 的 updateAll 会挂起：桌面刷新不是本测试要验证的东西。
            events = ControlEventStore(context, database),
            capabilities = capabilities,
        )

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `unconfirmed receipt parks the row and keeps the optimistic flip`() = runBlocking {
        nextReceipt = ControlReceipt.AcceptedUnconfirmed("msg-1", UnconfirmedReason.NO_CONFIRMATION)

        val outcome = useCase.executeInline(VEHICLE, LOCK, "password")

        assertTrue(outcome is ControlOutcome.Unconfirmed)
        val row = queue.all().single()
        assertEquals(ControlQueueStatus.SENT_UNCONFIRMED, row.status)
        val verification = StatusMirror.peek(context)?.verification
        assertEquals("上锁", verification?.label)
        assertEquals(VerificationPhase.WAITING, verification?.phase)
        assertEquals(UnconfirmedReason.NO_CONFIRMATION, verification?.reason)
        // 已发出待确认：保留点击时翻过去的"已上锁"，否则图标会在回执到达时跳回未上锁。
        assertEquals("上锁", StatusMirror.activeEffect(context))
        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertEquals(
            ControlEventOutcome.UNCONFIRMED,
            database.controlEvents().since(VEHICLE.vin, 0L).single().outcome,
        )
    }

    @Test
    fun `momentary command accepted without evidence does not open a verification window`() = runBlocking {
        nextReceipt = ControlReceipt.AcceptedUnconfirmed("msg-horn", UnconfirmedReason.NO_CONFIRMATION)

        val outcome = useCase.executeInline(VEHICLE, FIND_CAR, "password")

        // 鸣笛没有可回读的目标状态：只能说“已发送”，不能进 10 分钟待确认，
        // 更不能把门锁/空调/充电按钮一起锁死。
        assertTrue(outcome is ControlOutcome.Sent)
        assertEquals(ControlQueueStatus.UNVERIFIED, queue.all().single().status)
        assertNull(StatusMirror.peek(context)?.verification)
        assertNull(StatusMirror.activeEffect(context))
        assertEquals(
            ControlEventOutcome.UNCONFIRMED,
            database.controlEvents().since(VEHICLE.vin, 0L).single().outcome,
        )
    }

    @Test
    fun `the same command is ignored while waiting for confirmation`() = runBlocking {
        nextReceipt = ControlReceipt.AcceptedUnconfirmed("msg-1", UnconfirmedReason.NO_CONFIRMATION)
        useCase.executeInline(VEHICLE, LOCK, "password")

        nextReceipt = ControlReceipt.Confirmed("msg-2", "已完成", ConfirmationSource.GATEWAY)
        val second = useCase.executeInline(VEHICLE, AC_ON, "password")

        assertTrue(second is ControlOutcome.Ignored)
        assertEquals(1, queue.all().size)
        assertEquals(ControlQueueStatus.SENT_UNCONFIRMED, queue.all().single().status)
    }

    @Test
    fun `gateway confirmation writes succeeded and the optimistic effect`() = runBlocking {
        nextReceipt = ControlReceipt.Confirmed("msg-1", "已完成", ConfirmationSource.GATEWAY)

        val outcome = useCase.executeInline(VEHICLE, LOCK, "password")

        assertTrue(outcome is ControlOutcome.Completed)
        assertEquals(ControlQueueStatus.SUCCEEDED, queue.all().single().status)
        assertEquals("上锁", StatusMirror.activeEffect(context))
        assertNull(StatusMirror.peek(context)?.verification)
        assertEquals(
            ControlEventOutcome.CONFIRMED,
            database.controlEvents().since(VEHICLE.vin, 0L).single().outcome,
        )
    }

    @Test
    fun `telemetry confirmation closes as executed`() = runBlocking {
        nextReceipt = ControlReceipt.Confirmed(null, "车辆状态已确认", ConfirmationSource.TELEMETRY)

        val outcome = useCase.executeInline(VEHICLE, TRUNK_OPEN, "password")

        assertTrue(outcome is ControlOutcome.Completed)
        assertEquals(ControlQueueStatus.EXECUTED, queue.all().single().status)
        assertEquals("开后备箱", StatusMirror.activeEffect(context))
    }

    @Test
    fun `an exception still closes as failed`() = runBlocking {
        nextError = IllegalStateException("控车请求发送失败")

        val outcome = useCase.executeInline(VEHICLE, LOCK, "password")

        assertTrue(outcome is ControlOutcome.Failed)
        assertEquals(ControlQueueStatus.FAILED, queue.all().single().status)
        assertNull(StatusMirror.peek(context)?.verification)
    }

    @Test
    fun `typed failure keeps its actionable reason visible`() = runBlocking {
        nextReceipt = ControlReceipt.Failed(
            ControlFailure(
                kind = ControlFailureKind.PASSWORD_INVALID,
                userMessage = "操作密码不正确，请重新输入后再试。",
            ),
        )

        val outcome = useCase.executeInline(VEHICLE, LOCK, "password")

        assertTrue(outcome is ControlOutcome.Failed)
        val failure = (outcome as ControlOutcome.Failed).failure
        assertEquals(ControlFailureKind.PASSWORD_INVALID, failure.kind)
        assertTrue(failure.needsPassword)
        assertEquals(ControlQueueStatus.FAILED, queue.all().single().status)
        assertEquals("操作密码不正确，请重新输入后再试。", StatusMirror.peek(context)?.controlMessage)
        assertTrue(StatusMirror.peek(context)?.controlFailed == true)
        assertNull(StatusMirror.activeEffect(context))
        assertEquals(
            ControlEventOutcome.FAILED,
            database.controlEvents().since(VEHICLE.vin, 0L).single().outcome,
        )
    }

    @Test
    fun `unknown delivery is parked as unconfirmed instead of failed`() = runBlocking {
        nextReceipt = ControlReceipt.Failed(
            ControlFailure(
                kind = ControlFailureKind.DELIVERY_UNKNOWN,
                userMessage = "可能已发出，但没收到平台响应。",
            ),
        )

        val outcome = useCase.executeInline(VEHICLE, LOCK, "password")

        assertTrue(outcome is ControlOutcome.Unconfirmed)
        assertEquals(ControlQueueStatus.SENT_UNCONFIRMED, queue.all().single().status)
        assertEquals(VerificationPhase.WAITING, StatusMirror.peek(context)?.verification?.phase)
        // 可能已发出：保留点击时翻过去的乐观状态，但只作为待确认展示，不写事件证据。
        assertEquals("上锁", StatusMirror.activeEffect(context))
        assertEquals(true, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `system enqueue pins the current session epoch on the queue row`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        session.selectVehicle(VEHICLE.vin, VEHICLE.carType, "我的 B01")
        StatusMirror.clear(context)
        StatusCache(context).write(telemetry(), "我的 B01")

        val decision = useCase.enqueue(AC_ON)
        assertTrue(decision is ControlDecision.Accepted)
        val accepted = decision as ControlDecision.Accepted
        val currentEpoch = session.session.first()?.sessionEpoch
        assertEquals(currentEpoch, queue.sessionEpoch(accepted.pendingId))
    }

    @Test
    fun `system enqueue rejects a cached unsupported ability before touching the queue`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        session.selectVehicle(VEHICLE.vin, VEHICLE.carType, "我的 B01")
        StatusMirror.clear(context)
        StatusCache(context).write(telemetry(), "我的 B01")
        // 云端明确给过能力组，但不包含遮阳帘；这是“已知但不支持”，必须硬拒绝。
        capabilities.save(
            "account-A",
            listOf(
                Vehicle(
                    vin = VEHICLE.vin,
                    carType = VEHICLE.carType,
                    nickname = VEHICLE.nickname,
                    capabilities = VehicleCapabilities(funcConfig = setOf("seat_heat")),
                ),
            ),
        )

        val decision = useCase.enqueue(ControlCommands.byLabel("开遮阳帘")!!)

        assertTrue(decision is ControlDecision.Ignored)
        assertTrue((decision as ControlDecision.Ignored).reason.contains("不支持"))
        assertTrue("被门禁拒绝的指令不能落队列", queue.all().isEmpty())
    }

    @Test
    fun `system enqueue allows when the capability cache is unknown`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        session.selectVehicle(VEHICLE.vin, VEHICLE.carType, "我的 B01")
        StatusMirror.clear(context)
        StatusCache(context).write(telemetry(), "我的 B01")
        // 没有缓存（首次登录/旧版本）时不能把“未知”当成“不支持”。
        assertTrue(useCase.enqueue(ControlCommands.byLabel("开遮阳帘")!!) is ControlDecision.Accepted)
    }

    @Test
    fun `runQueued claims a queued row and sends it exactly once`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        session.selectVehicle(VEHICLE.vin, VEHICLE.carType, "我的 B01")
        useCase.rememberPassword("1234")
        StatusMirror.clear(context)
        StatusCache(context).write(telemetry(), "我的 B01")
        nextReceipt = ControlReceipt.Confirmed("msg-1", "已完成", ConfirmationSource.GATEWAY)

        val accepted = useCase.enqueue(AC_ON) as ControlDecision.Accepted
        // 入队后只有一行 PENDING；谁都没发过。
        assertEquals(ControlQueueStatus.PENDING, queue.all().single().status)
        assertEquals("开空调", StatusMirror.peek(context)?.queuedLabel)

        val outcome = useCase.runQueued(accepted.pendingId, AC_ON)

        assertTrue(outcome is ControlOutcome.Completed)
        val row = queue.all().single()
        assertEquals(ControlQueueStatus.SUCCEEDED, row.status)
        // 只发送一次：不新建行，也不会让 Worker 再发一遍。
        assertEquals(1, queue.all().size)
        assertEquals("开空调", StatusMirror.activeEffect(context))
        // 排队标记必须撤掉，桌面不再挂在"已排队"。
        assertNull(StatusMirror.peek(context)?.queuedLabel)
    }

    @Test
    fun `runQueued refuses a row already claimed by the worker`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        session.selectVehicle(VEHICLE.vin, VEHICLE.carType, "我的 B01")
        useCase.rememberPassword("1234")
        nextReceipt = ControlReceipt.Confirmed("msg-1", "已完成", ConfirmationSource.GATEWAY)

        val accepted = useCase.enqueue(AC_ON) as ControlDecision.Accepted
        // 模拟 Worker 先一步抢占了这一行。
        assertTrue(queue.markRunning(accepted.pendingId))

        val outcome = useCase.runQueued(accepted.pendingId, AC_ON)

        assertTrue(outcome is ControlOutcome.Ignored)
        assertTrue(database.controlEvents().since(VEHICLE.vin, 0L).isEmpty())
    }

    @Test
    fun `extra pending verification blocks a new command`() = runBlocking {
        // 当前一条已经裁决为“未生效”，但镜像里还剩另一条等待确认的指令。
        // 这时从系统入口直接 enqueue 也必须被拒绝，不能只看当前 verification 的 phase。
        StatusMirror.clear(context)
        StatusCache(context).write(telemetry(), "我的 B01")
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION)
        StatusMirror.markSentUnconfirmed(context, "开空调", UnconfirmedReason.NO_CONFIRMATION)
        StatusMirror.markVerificationResult(context, "上锁", VerificationPhase.FAILED)
        assertEquals(1, StatusMirror.peek(context)?.verificationExtraCount)

        val decision = useCase.enqueue(AC_ON)

        assertTrue(decision is ControlDecision.Ignored)
        assertTrue(queue.all().isEmpty())
    }

    @Test
    fun `late confirmation after same-account relogin only closes the old queue row`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        senderStarted = CompletableDeferred()
        senderGate = CompletableDeferred()
        nextReceipt = ControlReceipt.Confirmed("msg-1", "已完成", ConfirmationSource.GATEWAY)

        var outcome: ControlOutcome? = null
        val job = launch(Dispatchers.Default) {
            outcome = useCase.executeInline(VEHICLE, LOCK, "password")
        }
        senderStarted!!.await()

        // 同账号重新登录：accountId 和 VIN 都没变，但上一段会话的请求已经失效。
        session.save("13800000000", oldAuth(), gatewayAuth())
        senderGate!!.complete(Unit)
        job.join()

        assertTrue(outcome is ControlOutcome.Completed)
        // 旧队列行照常结案，便于之后清理；但事件账本和镜像不能写进新会话。
        assertEquals(ControlQueueStatus.SUCCEEDED, queue.all().single().status)
        assertTrue(database.controlEvents().since(VEHICLE.vin, 0L).isEmpty())
        assertNull(StatusMirror.activeEffect(context))
    }

    @Test
    fun `cancelling while waiting for admission does not leave a running row`() = runBlocking {
        StatusMirror.clear(context)
        // 确定性闸门：等 admission 任务体（enqueue + markRunning）已经完成、
        // 但调用方还没从 withContext(NonCancellable) 返回时，再取消。
        val gated = GatedAdmissionQueue()
        val gatedUseCase = buildUseCase(gated)
        val job = launch(Dispatchers.Default) {
            gatedUseCase.executeInline(VEHICLE, LOCK, "password")
        }
        // 全量门禁在 Windows 上会和 Robolectric 的类加载/DB 初始化抢 CPU；15s 仍偶发超时一次。
        // 这里只证明“取消前 admission 已经跑完”，放宽等待不改变被测语义。
        withTimeout(30_000) { gated.admitted.await() }
        // 不能 cancelAndJoin：admission 段是 NonCancellable，取消要等它跑完。
        job.cancel()
        gated.releaseGate()
        job.join()

        // 这里断言的是“最终一定转 UNCERTAIN”，不是“多快转”。
        // Windows 上跑全量时，Robolectric 类加载 + Room 初始化会把 CPU 抢满，15s 已经实测超时过；
        // 条件满足就会立刻退出，正常路径仍是毫秒级，只有机器被压死时才用得上这段余量。
        withTimeout(60_000) {
            while (queue.all().none { it.status == ControlQueueStatus.UNCERTAIN }) delay(20)
        }
        val row = queue.all().single()
        assertEquals(
            "已经 claim 的行必须转 UNCERTAIN，不能退回 PENDING 被重放",
            ControlQueueStatus.UNCERTAIN,
            row.status,
        )
        // UNCERTAIN 仍会在 15 分钟裁决窗内算“活动”，这是有意的防重发；
        // 这里只确认没有永久 RUNNING（那才是会一直挡到进程重启的状态）。
        assertTrue(queue.all().none { it.status == ControlQueueStatus.RUNNING })
    }

    @Test
    fun `cancelling while waiting for send queue does not resend`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        session.selectVehicle(VEHICLE.vin, VEHICLE.carType, "我的 B01")
        useCase.rememberPassword("1234")
        StatusMirror.clear(context)
        StatusCache(context).write(telemetry(), "我的 B01")
        nextReceipt = ControlReceipt.Confirmed("msg-1", "已完成", ConfirmationSource.GATEWAY)

        val gatedSend = GatedSendQueue()
        val gatedUseCase = buildUseCase(admissionQueue, gatedSend)
        val job = launch(Dispatchers.Default) {
            gatedUseCase.executeInline(VEHICLE, LOCK, "password")
        }
        withTimeout(15_000) { gatedSend.blockStarted.await() }

        // 调用方在发送队列窗口被取消；worker 属于队列独立作用域，随后才放行任务体。
        job.cancel()
        gatedSend.releaseGate()
        job.join()

        withTimeout(15_000) {
            while (senderCalls == 0) delay(20)
        }
        delay(100)

        // 既有设计（本次只钉契约、不改行为）：调用方取消时任务体还在发送队列独立 worker
        // 作用域里，放行后已 claim 的指令仍会完成一次 HTTP；迟到的 Confirmed 回执把中间
        // 临时落下的 UNCERTAIN 纠正成 SUCCEEDED，账本按同一 pendingId 只留一条记录。
        assertEquals("取消后 worker 仍把已 claim 指令发出一次", 1, senderCalls)
        val row = queue.all().single()
        assertEquals(ControlQueueStatus.SUCCEEDED, row.status)
        val events = database.controlEvents().since(VEHICLE.vin, 0L)
        assertEquals(1, events.size)
        assertEquals(ControlEventOutcome.CONFIRMED, events.single().outcome)
    }

    /** 在发送任务体进入 `sendBody` 前停住，供取消用例注入确定性窗口。 */
    private class GatedSendQueue : SerialQueue("test-send") {
        val blockStarted = CompletableDeferred<Unit>()
        private val release = CompletableDeferred<Unit>()

        override suspend fun <T> run(block: suspend () -> T): T = super.run {
            blockStarted.complete(Unit)
            release.await()
            block()
        }

        fun releaseGate() = release.complete(Unit)
    }

    /** 在 admission 任务体完成后、`run` 返回前停住，供取消用例注入确定性窗口。 */
    private class GatedAdmissionQueue : SerialQueue("test-admission") {
        val admitted = CompletableDeferred<Unit>()
        private val release = CompletableDeferred<Unit>()

        override suspend fun <T> run(block: suspend () -> T): T {
            val value = super.run(block)
            admitted.complete(Unit)
            release.await()
            return value
        }

        fun releaseGate() {
            release.complete(Unit)
        }
    }

    private fun oldAuth(account: String = "account-A") = OldAuth(
        accountId = account,
        token = "T".repeat(64),
        refreshToken = "refresh-old",
        tokenExpired = "3600",
        tokenObtainedAtMs = 1_700_000_000_000L,
    )

    private fun gatewayAuth(account: String = "account-A") = GatewayAuth(
        accountId = account,
        accessToken = "access-token",
        refreshToken = "gateway-refresh",
        signKey = ByteArray(32) { it.toByte() },
        expiresAtMs = 1_700_003_600_000L,
    )

    private fun telemetry() = VehicleStatus(
        vin = VIN,
        capturedAtMs = 1_000L,
        soc = 55.0,
        rangeKm = 300.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = false,
        chargeState = 0,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = listOf(null, null, null, null),
        latitude = null,
        longitude = null,
        signals = emptyMap(),
    )

    private companion object {
        const val VIN = "LPAB1234567890626"
        val VEHICLE = Vehicle(vin = VIN, carType = "B01", nickname = "我的 B01")
        val LOCK = ControlCommands.byLabel("上锁")!!
        val AC_ON = ControlCommands.byLabel("开空调")!!
        val TRUNK_OPEN = ControlCommands.byLabel("开后备箱")!!
        val FIND_CAR = ControlCommands.byLabel("鸣笛寻车")!!
    }
}
