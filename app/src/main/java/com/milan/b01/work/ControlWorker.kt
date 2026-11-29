package com.milan.b01.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.StoredSession
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.ControlAdjudication
import com.milan.b01.domain.ControlCompletionResult
import com.milan.b01.domain.ControlExecutionGate
import com.milan.b01.domain.ControlPreState
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 相位补画的进程级 scope：只为"执行中"那一帧服务，不参与任何结果判断。 */
private val repaintScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
 * 终态后的收尾：
 * - 指令真的发出去了（成功 / 仅发出 / 无证据），**一定要**补拉一份车况：
 *   只翻控制字段的乐观值不够，桌面上的续航、SOC、车门/后备箱真实状态和时间戳
 *   都得跟着更新，否则用户看到的是“时间变了、数据没变”；
 * - 失败/重试耗尽：只写失败文案，不刷新无关的 SOC/续航/位置；
 * - 车端遥测有滞后，所以发出后隔几秒再补第二遍（见 [refreshStatusOnce]）。
 */
class ControlWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private val app: AppUseCases by lazy { AppUseCases.of(applicationContext) }
    private val queue: ControlQueue by lazy { app.controlQueue }
    /**
     * 与首页 inline 共用的终态实现。Worker 只负责 claim、发送和把 [WorkAction]
     * 映射成 WorkManager 的结果；回执如何裁决、镜像何时收尾，全部在这里统一。
     */
    private val completion by lazy { app.controlCompletion }

    /** 本条指令真正开始下发的时刻；事件账本按它入窗，不能被“今天才结案”顶到最近一次。 */
    private var issuedAtMs: Long = 0L

    /** 发送前用最新镜像重算的 preState；入队时的值可能已经过期几分钟。 */
    private var sendPreState: String? = null

    /** 指令是否真的发出去了；发出去了就要补拉车况，把桌面刷新成车端真实状态。 */
    private var refreshAfterControl = false

    /**
     * 刚发的指令是不是空调（cmdid 170）。空调类的车内温度只有空调运行后才由车端抽样上报，
     * 6 秒那遍基本拿不到，所以额外补一遍慢刷新（见 [refreshStatusOnce]）。
     */
    private var climateLagging = false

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
        climateLagging = false
        sendPreState = null
        // 老版本入队的 Work 没有 id：pendingId = 0 时无法定位队列行，只能放弃。
        val pendingId = inputData.getLong(KEY_PENDING_ID, 0L)
        if (pendingId <= 0) return Result.success()

        val row = queue.find(pendingId) ?: run {
            // 行已经不在了：队列被别处收口，但镜像里的"已排队"没人清，就会挂到 TTL 才消失。
            clearSilentQueue(inputData.getString(KEY_COMMAND).orEmpty(), "指令已结束，未下发")
            return Result.success()
        }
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
            // 同一辆车只是登录代次变了：镜像仍显示这台车的"已排队"，必须换成一句明确的话。
            if (ownerSession?.selectedVin == row.vehicleId) {
                clearSilentQueue(row.commandType, "登录状态已变化，指令未下发")
            }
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
                // 这里交给共享终态处理器，同步把镜像转成“结果确认中”并记一条事件。
                completion.handleCancellation(
                    pendingId = pendingId,
                    vehicleId = row.vehicleId,
                    label = row.commandType,
                    issuedAtMs = startedAt,
                    allowed = true,
                )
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
                ignoreFailure { app.controlMirror.begin(command.label, row.vehicleId) }
                // "执行中"这一帧交给后台画，不 await：一次 Glance 重绘 100–300ms，
                // 等它画完再发 HTTP，等于让每一次控车都慢一截（与 ControlRunService 同一规则）。
                repaintScope.launch { ignoreFailure { app.surfaceNotifier.refresh() } }

                // 发送前已经重算并随 markRunning 落库；这里不能再拿入队时的旧值。
                val receipt = app.vehicles.sendControl(
                    vin = row.vehicleId,
                    carType = stored.selectedCarType,
                    command = command,
                    opPassword = opPassword,
                    preState = sendPreState,
                )
                mirrorWritesAllowed = currentSessionStillExpected()
                val result = completion.handleReceipt(
                    pendingId = pendingId,
                    vehicleId = row.vehicleId,
                    label = command.label,
                    command = command,
                    receipt = receipt,
                    issuedAtMs = issuedAtMs,
                    allowed = mirrorWritesAllowed,
                )
                // 只要有东西发到了车端（成功、仅发出、或没拿到证据），就补一份车况：
                // 成功也要补，否则小组件只有被控字段翻转，SOC/续航/时间仍是旧的。
                if (result.deliveredToCar()) refreshAfterControl = true
                if (command.id == CLIMATE_CMD_ID) climateLagging = true
                result.toWorkResult()
            } catch (e: CancellationException) {
                // 系统取消（进程回收 / 用户停用）**不是**执行结果：请求可能已经发到车端。
                // 停在 UNCERTAIN，等下一份新鲜车况裁决（见 ControlAdjudication）。
                withContext(NonCancellable) {
                    mirrorWritesAllowed = currentSessionStillExpected()
                    completion.handleCancellation(
                        pendingId = pendingId,
                        vehicleId = row.vehicleId,
                        label = command.label,
                        issuedAtMs = issuedAtMs,
                        allowed = mirrorWritesAllowed,
                    )
                }
                throw e
            } catch (e: Exception) {
                mirrorWritesAllowed = currentSessionStillExpected()
                val result = completion.handleException(
                    pendingId = pendingId,
                    vehicleId = row.vehicleId,
                    label = command.label,
                    command = command,
                    error = e,
                    issuedAtMs = issuedAtMs,
                    allowed = mirrorWritesAllowed,
                )
                if (result.deliveredToCar()) refreshAfterControl = true
                result.toWorkResult()
            }
        }
        // 终态后的车况补拉放在控车互斥锁之外：两遍取数加起来要十几秒，
        // 不能拦住用户紧接着点的下一条指令。
        if (refreshAfterControl) refreshStatusOnce(climatePass = climateLagging)
        return result
    }

    private fun preStateNow(label: String, vehicleId: String): String {
        // 只读原始遥测：展示层 effect 可能是上一条指令的乐观推断，不能当因果证据。
        val snapshot = runCatching { app.controlMirror.peekObserved() }.getOrNull()
        if (snapshot == null || snapshot.vin != vehicleId) return ControlPreState.UNKNOWN
        return ControlAdjudication.preStateOf(label, StatusMapper.fromSnapshot(snapshot, vehicleId))
    }

    /** WorkManager 只关心“成功/重试/失败”；裁决细节全在共享类里。 */
    private fun ControlCompletionResult.toWorkResult(): Result = when (workAction) {
        ControlCompletionResult.WorkAction.SUCCESS -> Result.success()
        ControlCompletionResult.WorkAction.RETRY -> Result.retry()
        ControlCompletionResult.WorkAction.FAILURE -> Result.failure()
    }

    /** 静默结案（行不在了/登录代次变了）：队列已收口，但镜像里的"已排队"得由这里换成人能看懂的话。 */
    private suspend fun clearSilentQueue(label: String, message: String) {
        if (label.isBlank()) return
        val vin = liveSessionOrNull()?.selectedVin.orEmpty()
        try {
            app.controlMirror.finish(message, vin, true)
            app.surfaceNotifier.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 展示层写失败不影响结论：队列行已经收口，下一次刷新会重画。
        }
    }

    /** 执行前的失败（没登录、没密码、指令不认识、切车）：结案并清掉"已排队"。 */
    private suspend fun fail(pendingId: Long, message: String, vehicleId: String): Result {
        queue.markFinished(pendingId, ControlQueueStatus.FAILED)
        mirrorWritesAllowed = currentSessionStillExpected()
        finish(message, vehicleId, failed = true)
        return Result.failure()
    }

    /**
     * 控车后的车况补拉：**同步**拉，发两遍。
     *
     * 第一遍在终态后立刻拉：把 SOC/续航/位置/车门真实状态和“车况 HH:mm”一起换新，
     * 桌面不再只有被控字段翻转、数字和分钟数却还是上一条指令之前的。
     * 第二遍隔 [STATUS_LAG_MS]：车端遥测普遍晚几秒才反映刚下发的指令，
     * 只拉一次会拿到“指令前”的快照，桌面看起来像是没生效。
     *
     * 查询失败只吞掉，不能改写控车本身的终态；也不能占住执行锁（调用点在锁外）。
     *
     * 空调类指令再加第三遍（[climatePass]）：车内温度是空调运行后才抽样上报的慢信号，
     * 6 秒那遍通常还是空值，用户看到的是"车内温度获取不到/很慢"。
     */
    private suspend fun refreshStatusOnce(climatePass: Boolean = false) {
        // 第一遍：终态后立刻换新，桌面马上能看到最新 SOC/续航/时间。
        ignoreFailure { AppUseCases.of(applicationContext).statusRefresh.execute() }
        // 第二遍：等车端遥测跟上；Work 被系统取消就到此为止，不再补。
        try {
            delay(STATUS_LAG_MS)
        } catch (_: CancellationException) {
            return
        }
        ignoreFailure { AppUseCases.of(applicationContext).statusRefresh.execute() }
        if (!climatePass) return
        try {
            delay(CLIMATE_TEMP_LAG_MS)
        } catch (_: CancellationException) {
            return
        }
        ignoreFailure { AppUseCases.of(applicationContext).statusRefresh.execute() }
    }

    /** 清掉"执行中/已排队"标记并刷新小组件；[message] 为 null 表示成功。 */
    private suspend fun finish(message: String?, vehicleId: String, failed: Boolean = false) {
        // 镜像/桌面刷新失败只是展示问题：绝不能让已经写入终态的指令被外层 catch 再改成 FAILED。
        // 账号/车辆已经切换时只写队列终态，避免旧账号的控车结果盖到新账号首页/小组件。
        if (mirrorWritesAllowed) {
            ignoreFailure { app.controlMirror.finish(message, vehicleId, failed) }
            // 三个磁贴和两个小组件一起刷，不能等 2 分钟 TTL。
            ignoreFailure { app.surfaceNotifier.refresh() }
        }
    }

    companion object {
        /** 输入数据的指令键；入队在 `ExecuteControlCommandUseCase` / `ReplayPendingCommandsUseCase`。 */
        const val KEY_COMMAND = "command"

        /** 队列行 id；同时是这条 Work 的唯一名 `milan_control_<id>` 的一部分。 */
        const val KEY_PENDING_ID = "pending_id"

        /** 超过这个时长的 RUNNING 视为上一进程遗留；必须大于一次控车的最大执行时长。 */
        private const val STALE_RUNNING_MS = 5L * 60 * 1000

        /**
         * 控车后第二遍车况的等待时间。车端遥测一般 3–8 秒才反映刚下发的指令；
         * 太短拿到的是指令前快照，太长会把 Work 拖成后台长任务。
         */
        private const val STATUS_LAG_MS = 6_000L

        /**
         * 空调指令后的第三遍等待。车内温度不是随车况实时算的，车端按分钟级抽样写入；
         * 20 秒是"车端已经能回一个新值"和"不把 Work 拖成后台长任务"之间的折中。
         */
        private const val CLIMATE_TEMP_LAG_MS = 20_000L

        /** 空调的 cmdid（开关/极速/精确设定都是这一条）。 */
        private const val CLIMATE_CMD_ID = "170"
    }
}
