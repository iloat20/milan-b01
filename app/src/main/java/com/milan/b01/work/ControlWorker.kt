package com.milan.b01.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.milan.b01.data.ControlCommandTtl
import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureClassifier
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.StoredSession
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.toQueueStatus
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.ControlAdjudication
import com.milan.b01.domain.ControlExecutionGate
import com.milan.b01.domain.ControlPreState
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.util.ignoreFailure
import com.milan.b01.widget.SurfaceRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 磁贴与小组件触发的一次性控车任务。
 *
 * 状态机的三段与本文件的三处一一对应：
 * 1. 入队时（`ExecuteControlCommandUseCase`）写 `PENDING`，界面显示"已排队"；
 * 2. **本文件开始执行**时才写 `RUNNING` 并把界面切到"执行中"——之前那种"入队即执行中"
 *    会让用户以为指令已经在路上，实际可能还排在 Doze 的队列里；
 * 3. 结束写 `SUCCEEDED / FAILED / CANCELLED / UNVERIFIED`，界面回到可点状态。
 *
 * 两条硬约束：
 * - 入口必须读队列行状态，只有 `PENDING` 才能执行；WorkManager 重投递同一条 Work 时，
 *   已经是 `UNCERTAIN/SENT_UNCONFIRMED/RUNNING` 的行不能再发第二次。
 * - `markRunning` 是 `WHERE status='PENDING'` 的原子 claim；claim 失败直接退出。
 *
 * 终态后只做必要的控车收尾：
 * - 成功：`noteSuccess()` 把控制字段的乐观值写进镜像并刷小组件，不整份拉车况；
 * - 待确认：才补一次车况查询，用于裁决“已发出但没拿到执行证据”的指令；
 * - 失败/重试耗尽：只写失败文案，不刷新无关的 SOC/续航/位置。
 */
class ControlWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val queue: ControlQueue by lazy { ControlQueue(applicationContext) }
    private val events: ControlEventStore by lazy { ControlEventStore(applicationContext) }

    /** 本条指令真正开始下发的时刻；事件账本按它入窗，不能被“今天才结案”顶到最近一次。 */
    private var issuedAtMs: Long = 0L

    /** 发送前用最新镜像重算的 preState；入队时的值可能已经过期几分钟。 */
    private var sendPreState: String? = null

    /** 是否需要再拉一次车况来裁决“已发出但没拿到执行证据”的指令；成功/失败都不拉整份车况。 */
    private var refreshAfterControl = false

    /** 本次发送所属的会话/车辆；用于在慢请求返回后识别“用户已经换号/换车”。 */
    private var expectedAccountId = ""
    private var expectedVehicleId = ""
    private var expectedSessionEpoch = 0L

    /** 网络请求期间账号/车辆可能已经切换；此时队列终态照写，但不能再污染新账号的展示镜像。 */
    private var mirrorWritesAllowed = true

    private suspend fun currentSessionStillExpected(): Boolean {
        if (expectedAccountId.isBlank()) return true
        val live = liveSessionOrNull() ?: return false
        return live.accountId == expectedAccountId &&
            live.selectedVin == expectedVehicleId &&
            live.sessionEpoch == expectedSessionEpoch
    }

    private suspend fun queuedSessionStillCurrent(epoch: Long, vehicleId: String): Boolean {
        val live = liveSessionOrNull() ?: return false
        return live.sessionEpoch == epoch && live.selectedVin == vehicleId
    }

    /** 读会话失败按“无会话”处理，但协程取消必须继续抛出，不能被 runCatching 吞掉。 */
    private suspend fun liveSessionOrNull(): StoredSession? = try {
        SessionRepository(applicationContext).session.first()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    override suspend fun doWork(): Result {
        refreshAfterControl = false
        sendPreState = null
        // 老版本入队的 Work 没有 id：pendingId = 0 时无法定位队列行，只能放弃。
        val pendingId = inputData.getLong(KEY_PENDING_ID, 0L)
        if (pendingId <= 0) return Result.success()

        val row = queue.find(pendingId) ?: return Result.success()
        // 行在入队时钉住的登录代次必须与当前会话一致；同账号重登、老版本无账本的行
        // 都不允许发送。只结队列，不写事件/镜像，避免把上一段会话的动作带进新会话。
        val queuedEpoch = queue.sessionEpoch(pendingId)
        val ownerSession = liveSessionOrNull()
        if (queuedEpoch == null ||
            ownerSession == null ||
            ownerSession.sessionEpoch != queuedEpoch ||
            ownerSession.selectedVin != row.vehicleId
        ) {
            queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
            return Result.success()
        }
        // 先钉住起跑会话：下面任何 fail() 都按它判断是否可以写镜像，
        // 不能等读完密码才设置，否则中途重登的失败文案会落到新账号。
        expectedAccountId = ownerSession.accountId
        expectedVehicleId = row.vehicleId
        expectedSessionEpoch = queuedEpoch
        // 硬 TTL：入队后可能被 Doze 压了很久，直到网络恢复才轮到本 Worker。
        // 到期的 PENDING 不能再进入发送段；只落 EXPIRED，不写车端事件。
        if (queue.isExpired(row)) {
            if (queue.expireIfPending(pendingId)) {
                mirrorWritesAllowed = currentSessionStillExpected()
                finish("排队已过期，未下发", row.vehicleId, failed = true)
            }
            return Result.success()
        }
        // 正常 Worker 不会重复进入同一条 RUNNING；能在这里看到它，说明上一轮执行已经中断
        // （进程被杀/Work 被停）。超过阈值的孤儿行先转 UNCERTAIN，避免永久占住 activeCount；
        // 新鲜 RUNNING 仍直接退出，交给正在执行的那一条。
        if (row.status == ControlQueueStatus.RUNNING) {
            val startedAt = row.startedAtMs ?: row.createdAt
            if (System.currentTimeMillis() - startedAt >= STALE_RUNNING_MS) {
                // 起跑时验证过一次；这里再读一次，避免刚好重登后把旧事件写进新会话。
                if (!queuedSessionStillCurrent(queuedEpoch, row.vehicleId)) {
                    queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
                    return Result.success()
                }
                // 上一轮执行线程已经不在了，但请求可能确实发出过。只改队列状态会导致
                // StatusMirror 里的“执行中”继续按 PENDING_TTL 显示，按钮也一直禁用；
                // 这里同步把镜像转成“结果确认中”，并记一条事件供后续裁决。
                queue.markUncertain(pendingId)
                events.recordBestEffort(
                    pendingId,
                    row.vehicleId,
                    row.commandType,
                    ControlEventOutcome.UNCONFIRMED,
                    atMs = startedAt,
                )
                ignoreFailure { StatusMirror.markUncertain(applicationContext, row.commandType, row.vehicleId) }
                ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }
            }
            return Result.success()
        }
        // 最关键的幂等闸门：只有 PENDING 才允许进入发送段。
        if (row.status != ControlQueueStatus.PENDING) return Result.success()

        val command = ControlCommands.resolve(row.commandType)
            ?: return fail(pendingId, "未知指令 ${row.commandType}", row.vehicleId)

        val session = SessionRepository(applicationContext)
        val stored = session.session.first()
            ?: return fail(pendingId, "登录已失效，请打开 App", row.vehicleId)
        if (stored.selectedVin.isBlank()) return fail(pendingId, "还没有选中车辆", row.vehicleId)
        // 队列行属于哪台车就发哪台车；用户已经切到另一台时，绝不能把旧车指令发到新车。
        if (row.vehicleId.isBlank() || row.vehicleId != stored.selectedVin) {
            return fail(pendingId, "车辆已切换，这条指令未下发", row.vehicleId)
        }
        // 入队账本必须仍然是当前会话；ownerSession 与 stored 之间也可能刚好发生重登。
        if (stored.sessionEpoch != queuedEpoch) {
            queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
            return Result.success()
        }
        expectedAccountId = stored.accountId
        expectedVehicleId = row.vehicleId
        expectedSessionEpoch = stored.sessionEpoch

        val opPassword = AppUseCases.of(applicationContext).opPassword.get()
        if (opPassword.isNullOrBlank()) return fail(pendingId, "先在 App 里设置操作密码", row.vehicleId)

        val result = ControlExecutionGate.mutex.withLock {
            // 等锁期间用户可能又切了车，重新读一次会话再决定。
            val live = session.session.first()
            // 账号已经换了：这条旧队列行不属于当前用户，不能再发，也不要把旧账号的
            // 失败文案写进新账号的镜像。登出流程通常会清掉队列表，这里只是兜底；
            // 必须落一个终态，否则这行会一直是 PENDING，之后可能被 Replay 当成
            // 新账号的指令补发（同一台车被两个账号绑定时尤其危险）。
            if (live == null ||
                live.accountId != stored.accountId ||
                live.sessionEpoch != stored.sessionEpoch
            ) {
                queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
                return@withLock Result.success()
            }
            if (live.selectedVin != row.vehicleId) {
                return@withLock fail(pendingId, "车辆已切换，这条指令未下发", row.vehicleId)
            }
            val startedAtMs = System.currentTimeMillis()
            issuedAtMs = startedAtMs
            // 等锁期间可能已经过了 TTL；必须在 claim 前再看一版最新行。
            val latestRow = queue.find(pendingId) ?: return@withLock Result.success()
            if (latestRow.status != ControlQueueStatus.PENDING) {
                return@withLock Result.success()
            }
            if (queue.isExpired(latestRow, startedAtMs)) {
                if (queue.expireIfPending(pendingId, startedAtMs)) {
                    mirrorWritesAllowed = currentSessionStillExpected()
                    finish("排队已过期，未下发", latestRow.vehicleId, failed = true)
                }
                return@withLock Result.success()
            }
            // 更新版本留下的并行 Work 可能同时被系统拉起：后入队的这条必须让路。
            // 早行即使还只是 PENDING，也说明它排在前面；返回 retry 让 WorkManager
            // 在退避后重新调度本条，而不是 success 后把行永久留在 PENDING。
            if (queue.earlierActiveCount(row.vehicleId, pendingId, row.createdAt, startedAtMs) > 0) {
                return@withLock Result.retry()
            }
            // 入队时的 preState 可能已经隔了几分钟；Doze 刚恢复/用户切车回来时，
            // 进入执行前必须用当前镜像重算一次，否则 MATCH/MISMATCH 的因果证据会失真。
            sendPreState = preStateNow(command.label, row.vehicleId)
            // 原子 claim：同一行被两个 Worker 抢到时，只有一个能拿到执行权。
            if (!queue.markRunning(pendingId, startedAtMs, sendPreState)) {
                // claim 失败可能是被另一个 Worker 抢走，也可能是刚好过期。
                // 只有后者可以转 EXPIRED；RUNNING 不能在这里被改成“未下发”。
                val afterClaim = queue.find(pendingId)
                if (afterClaim != null && queue.isExpired(afterClaim, System.currentTimeMillis())) {
                    if (queue.expireIfPending(pendingId, System.currentTimeMillis())) {
                        mirrorWritesAllowed = currentSessionStillExpected()
                        finish("排队已过期，未下发", row.vehicleId, failed = true)
                    }
                }
                return@withLock Result.success()
            }

            try {
                // 这里的 UI 刷新也在 try 内：它失败/被取消时行已经 RUNNING，不能让它裸奔。
                // UI 镜像失败不能阻断下发；它只是展示层，真正的结果以队列行为准。
                ignoreFailure { StatusMirror.beginControl(applicationContext, command.label, row.vehicleId) }
                ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }

                // 发送前已经重算并随 markRunning 落库；这里不能再拿入队时的旧值。
                val repository = AppUseCases.of(applicationContext).vehicles
                val receipt = repository.sendControl(
                    vin = row.vehicleId,
                    carType = stored.selectedCarType,
                    command = command,
                    opPassword = opPassword,
                    preState = sendPreState,
                )
                handleReceipt(pendingId, command.label, row.vehicleId, receipt)
            } catch (e: CancellationException) {
                // 系统取消（进程回收 / 用户停用）**不是**执行结果：请求可能已经发到车端。
                // 停在 UNCERTAIN，等下一份新鲜车况裁决（见 ControlAdjudication）。
                withContext(NonCancellable) {
                    queue.markUncertain(pendingId)
                    events.recordBestEffort(
                        pendingId,
                        row.vehicleId,
                        command.label,
                        ControlEventOutcome.UNCONFIRMED,
                        atMs = issuedAtMs,
                    )
                    // 取消可能发生在用户登出后：此时只结队列，不把“结果确认中”写进新账号。
                    mirrorWritesAllowed = currentSessionStillExpected()
                    if (mirrorWritesAllowed) {
                        ignoreFailure { StatusMirror.markUncertain(applicationContext, command.label, row.vehicleId) }
                        ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }
                    }
                }
                throw e
            } catch (e: Exception) {
                handleException(pendingId, command.label, row.vehicleId, e)
            }
        }
        // 终态后的车况刷新放在控车互斥锁之外：它可能要几秒，不能拦住下一条控车指令。
        if (refreshAfterControl) refreshStatusOnce()
        return result
    }

    private suspend fun handleReceipt(
        pendingId: Long,
        label: String,
        vehicleId: String,
        receipt: ControlReceipt,
    ): Result {
        mirrorWritesAllowed = currentSessionStillExpected()
        return when (receipt) {
        is ControlReceipt.Confirmed -> {
            queue.markFinished(pendingId, receipt.toQueueStatus())
            if (mirrorWritesAllowed) {
                events.recordBestEffort(
                    pendingId,
                    vehicleId,
                    label,
                    ControlEventOutcome.CONFIRMED,
                    atMs = issuedAtMs,
                )
                ignoreFailure { StatusMirror.noteSuccess(applicationContext, label, vehicleId) }
                finish(null, vehicleId)
            }
            Result.success()
        }

        is ControlReceipt.AcceptedUnconfirmed -> {
            markSentUnconfirmed(pendingId, label, vehicleId, receipt.reason)
            Result.success()
        }

        is ControlReceipt.Failed -> when (receipt.failure.kind) {
            // 确定没发出去才能自动补发；补发次数由队列行控制，Work 被延后不消耗次数。
            ControlFailureKind.NOT_DELIVERED -> retryOrFail(pendingId, label, vehicleId, receipt.failure)
            // 已发出/可能已发出：不能重试，只能等遥测裁决。
            ControlFailureKind.DELIVERY_UNKNOWN -> {
                markSentUnconfirmed(pendingId, label, vehicleId, UnconfirmedReason.NO_CONFIRMATION)
                Result.success()
            }
            // 密码/业务拒绝/车辆条件不满足：重试也只会得到同一个结果，直接结案。
            else -> failWith(pendingId, label, vehicleId, receipt.failure)
        }
        }
    }

    private suspend fun handleException(
        pendingId: Long,
        label: String,
        vehicleId: String,
        error: Exception,
    ): Result {
        // 异常路径同样可能发生在用户换号之后；先决定这次结果能不能写展示镜像。
        mirrorWritesAllowed = currentSessionStillExpected()
        val failure = ControlFailureClassifier.classify(error, label)
        return when (failure.kind) {
            ControlFailureKind.NOT_DELIVERED -> retryOrFail(pendingId, label, vehicleId, failure)
            ControlFailureKind.DELIVERY_UNKNOWN -> {
                markSentUnconfirmed(pendingId, label, vehicleId, UnconfirmedReason.NO_CONFIRMATION)
                Result.success()
            }
            else -> failWith(pendingId, label, vehicleId, failure)
        }
    }

    /**
     * 确定没送达：计数 + 退避重试。
     *
     * 只有 Worker 真正执行到这里才计数；WorkManager 因为没网/Doze 没启动的 Work 不会消耗次数。
     */
    private suspend fun retryOrFail(
        pendingId: Long,
        label: String,
        vehicleId: String,
        failure: ControlFailure,
    ): Result {
        val exhausted = queue.markRetry(pendingId)
        val retryRow = queue.find(pendingId)
        if (exhausted) {
            val expired = retryRow?.status == ControlQueueStatus.EXPIRED
            if (mirrorWritesAllowed) {
                if (expired) {
                    finish("排队已过期，未下发", vehicleId, failed = true)
                } else {
                    events.recordBestEffort(
                        pendingId,
                        vehicleId,
                        label,
                        ControlEventOutcome.FAILED,
                        atMs = issuedAtMs,
                    )
                    finish(failure.userMessage, vehicleId, failed = true)
                }
            }
            return Result.failure()
        }
        // 回到"已排队"：下一轮 Worker 会在网络可用时重新执行；界面不能显示成失败。
        if (mirrorWritesAllowed) {
            val ttlMs = retryRow?.let {
                (it.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(1L)
            } ?: ControlCommandTtl.ttlMs(label)
            ignoreFailure { StatusMirror.queueControl(applicationContext, label, vehicleId, ttlMs) }
            ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }
        }
        return Result.retry()
    }

    private suspend fun markSentUnconfirmed(
        pendingId: Long,
        label: String,
        vehicleId: String,
        reason: UnconfirmedReason,
    ) {
        queue.markSentUnconfirmed(pendingId)
        if (mirrorWritesAllowed) {
            events.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.UNCONFIRMED,
                atMs = issuedAtMs,
            )
            ignoreFailure { StatusMirror.markSentUnconfirmed(applicationContext, label, reason, vehicleId) }
            finish(null, vehicleId)
            // 立刻拿一份新鲜车况做裁决；WorkManager 的一次性任务在 Doze 下可能拖很久。
            refreshAfterControl = true
        }
    }

    private suspend fun failWith(
        pendingId: Long,
        label: String,
        vehicleId: String,
        failure: ControlFailure,
    ): Result {
        queue.markFinished(pendingId, ControlQueueStatus.FAILED)
        if (mirrorWritesAllowed) {
            events.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.FAILED,
                atMs = issuedAtMs,
            )
            finish(failure.userMessage, vehicleId, failed = true)
        }
        return Result.failure()
    }

    /** 发送前的最新下发前状态；镜像缺失/属于另一台车时按 UNKNOWN，不允许“同态即成功”。 */
    private fun preStateNow(label: String, vehicleId: String): String {
        // 只读原始遥测：展示层 effect 可能是上一条指令的乐观推断，不能当因果证据。
        val snapshot = runCatching { StatusMirror.peekObserved(applicationContext) }.getOrNull()
        if (snapshot == null || snapshot.vin != vehicleId) return ControlPreState.UNKNOWN
        return ControlAdjudication.preStateOf(label, StatusMapper.fromSnapshot(snapshot, vehicleId))
    }

    /** 执行前的失败（没登录、没密码、指令不认识、切车）：结案并清掉"已排队"。 */
    private suspend fun fail(pendingId: Long, message: String, vehicleId: String): Result {
        queue.markFinished(pendingId, ControlQueueStatus.FAILED)
        mirrorWritesAllowed = currentSessionStillExpected()
        finish(message, vehicleId, failed = true)
        return Result.failure()
    }

    /**
     * 待确认指令的裁决查询：**同步**拉一次车况。
     *
     * 只有“已发出、但没拿到执行证据”才需要：这一条可能是解锁/开空调真的执行了，
     * 也可能没有；必须用晚于下发时刻的遥测裁决，不能靠猜。
     * 成功回执不拉整份车况，避免把 SOC/续航/位置一起刷新；失败也不拉。
     * 查询失败只吞掉，不能改写控车本身的终态。
     */
    private suspend fun refreshStatusOnce() {
        ignoreFailure {
            AppUseCases.of(applicationContext).statusRefresh.execute()
        }
    }

    /** 清掉"执行中/已排队"标记并刷新小组件；[message] 为 null 表示成功。 */
    private suspend fun finish(message: String?, vehicleId: String, failed: Boolean = false) {
        // 镜像/桌面刷新失败只是展示问题：绝不能让已经写入终态的指令被外层 catch 再改成 FAILED。
        // 账号/车辆已经切换时只写队列终态，避免旧账号的控车结果盖到新账号首页/小组件。
        if (mirrorWritesAllowed) {
            ignoreFailure { StatusMirror.finishControl(applicationContext, message, failed, vehicleId) }
            // 三个磁贴和两个小组件一起刷，不能等 2 分钟 TTL。
            ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }
        }
    }

    companion object {
        /** 输入数据的指令键；入队在 `ExecuteControlCommandUseCase` / `ReplayPendingCommandsUseCase`。 */
        const val KEY_COMMAND = "command"

        /** 队列行 id；同时是这条 Work 的唯一名 `milan_control_<id>` 的一部分。 */
        const val KEY_PENDING_ID = "pending_id"

        /** 超过这个时长的 RUNNING 视为上一进程遗留；必须大于一次控车的最大执行时长。 */
        private const val STALE_RUNNING_MS = 5L * 60 * 1000
    }
}
