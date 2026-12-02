package com.milan.b01.domain

import com.milan.b01.data.ControlCommandTtl
import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureClassifier
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.toQueueStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.util.ignoreFailure

/**
 * 控车终态的唯一实现。
 *
 * 首页 inline 路径和 WorkManager Worker 路径共享这一段：回执分类、队列终态、事件账本、
 * 镜像相位、桌面刷新、失败重试预算。两条路径只保留各自的“怎么起跑”和“结果怎么返回”：
 * - inline：结果映射成 [ControlOutcome] 给首页卡片；
 * - Worker：结果映射成 WorkManager 的 success/retry/failure。
 *
 * 这里不碰网络、不碰会话；[allowed] 由调用方在拿到回执后根据发起时的会话 fence 计算。
 */
class ControlCompletionUseCase(
    private val queue: ControlQueue,
    private val mirror: ControlMirror,
    private val events: ControlEventStore?,
    private val surfaceNotifier: SurfaceNotifier,
) {

    suspend fun handleReceipt(
        pendingId: Long,
        vehicleId: String,
        label: String,
        command: ControlCommand,
        receipt: ControlReceipt,
        issuedAtMs: Long,
        allowed: Boolean,
        onRetry: ((Long, String) -> Unit)? = null,
    ): ControlCompletionResult = when (receipt) {
        is ControlReceipt.Confirmed -> confirmed(pendingId, vehicleId, label, receipt, issuedAtMs, allowed)
        is ControlReceipt.AcceptedUnconfirmed -> unconfirmed(
            pendingId = pendingId,
            vehicleId = vehicleId,
            label = label,
            command = command,
            reason = receipt.reason,
            issuedAtMs = issuedAtMs,
            allowed = allowed,
        )
        is ControlReceipt.Failed -> failure(
            pendingId = pendingId,
            vehicleId = vehicleId,
            label = label,
            command = command,
            failure = receipt.failure,
            issuedAtMs = issuedAtMs,
            allowed = allowed,
            onRetry = onRetry,
        )
    }

    suspend fun handleException(
        pendingId: Long,
        vehicleId: String,
        label: String,
        command: ControlCommand,
        error: Exception,
        issuedAtMs: Long,
        allowed: Boolean,
        onRetry: ((Long, String) -> Unit)? = null,
    ): ControlCompletionResult = failure(
        pendingId = pendingId,
        vehicleId = vehicleId,
        label = label,
        command = command,
        failure = ControlFailureClassifier.classify(error, label),
        issuedAtMs = issuedAtMs,
        allowed = allowed,
        onRetry = onRetry,
    )

    /**
     * 取消路径：请求可能已经到达车端，只能落 UNCERTAIN。
     * 调用方负责在 NonCancellable 里调用本方法，然后再把 CancellationException 抛出去。
     */
    suspend fun handleCancellation(
        pendingId: Long,
        vehicleId: String,
        label: String,
        issuedAtMs: Long,
        allowed: Boolean,
    ) {
        val moved = queue.markUncertain(pendingId)
        if (!allowed) {
            abandonMirror(vehicleId)
            return
        }
        if (!moved) {
            // 行已经落终态（成功/失败/过期）：不能再写 UNCONFIRMED，否则事件账本会把
            // 已确认的执行翻成“未知”。镜像仍需撤掉，避免首页残留执行中。
            finish(null, vehicleId)
            return
        }
        events?.recordBestEffort(
            pendingId,
            vehicleId,
            label,
            ControlEventOutcome.UNCONFIRMED,
            atMs = issuedAtMs,
        )
        ignoreFailure { mirror.markUncertain(label, vehicleId) }
        ignoreFailure { surfaceNotifier.refresh() }
    }

    private suspend fun confirmed(
        pendingId: Long,
        vehicleId: String,
        label: String,
        receipt: ControlReceipt.Confirmed,
        issuedAtMs: Long,
        allowed: Boolean,
    ): ControlCompletionResult {
        queue.markFinished(pendingId, receipt.toQueueStatus())
        if (allowed) {
            events?.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.CONFIRMED,
                atMs = issuedAtMs,
            )
            ignoreFailure { mirror.noteSuccess(label, vehicleId) }
            finish(null, vehicleId)
        } else {
            // 旧会话的请求：队列行已结案，镜像里那条"执行中/未上锁"也必须撤掉。
            abandonMirror(vehicleId)
        }
        return ControlCompletionResult.Confirmed
    }

    private suspend fun unconfirmed(
        pendingId: Long,
        vehicleId: String,
        label: String,
        command: ControlCommand,
        reason: UnconfirmedReason,
        issuedAtMs: Long,
        allowed: Boolean,
    ): ControlCompletionResult {
        // 瞬时动作没有可回读的目标状态：进 UNCERTAIN 只会占住 10 分钟窗口，
        // 对鸣笛/解锁枪没有任何证据价值。首页和 Worker 必须走同一条分支。
        if (command.momentary) {
            return sentWithoutProof(pendingId, vehicleId, label, issuedAtMs, allowed)
        }
        val moved = queue.markSentUnconfirmed(pendingId)
        if (!allowed) {
            abandonMirror(vehicleId)
            return ControlCompletionResult.Unconfirmed(reason)
        }
        if (moved) {
            events?.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.UNCONFIRMED,
                atMs = issuedAtMs,
            )
            ignoreFailure { mirror.markSentUnconfirmed(label, reason, vehicleId) }
        }
        // 无论是否真正迁入，都要清掉 pending 相位并刷桌面；已落终态的行不能被
        // UNCONFIRMED 回写，但首页也不能残留“执行中”。
        finish(null, vehicleId)
        return ControlCompletionResult.Unconfirmed(reason)
    }

    private suspend fun failure(
        pendingId: Long,
        vehicleId: String,
        label: String,
        command: ControlCommand,
        failure: ControlFailure,
        issuedAtMs: Long,
        allowed: Boolean,
        onRetry: ((Long, String) -> Unit)?,
    ): ControlCompletionResult = when (failure.kind) {
        ControlFailureKind.NOT_DELIVERED -> retryOrQueue(
            pendingId,
            vehicleId,
            label,
            failure,
            issuedAtMs,
            allowed,
            onRetry,
        )

        // "可能已发出但没收到响应"不是失败：落到待确认，等遥测裁决。
        // 瞬时动作同上：可能已发出，但本来就没有可回读的状态。
        ControlFailureKind.DELIVERY_UNKNOWN -> unconfirmed(
            pendingId = pendingId,
            vehicleId = vehicleId,
            label = label,
            command = command,
            reason = UnconfirmedReason.NO_CONFIRMATION,
            issuedAtMs = issuedAtMs,
            allowed = allowed,
        )

        else -> {
            queue.markFinished(pendingId, ControlQueueStatus.FAILED)
            if (allowed) {
                events?.recordBestEffort(
                    pendingId,
                    vehicleId,
                    label,
                    ControlEventOutcome.FAILED,
                    atMs = issuedAtMs,
                )
                finish(failure.userMessage, vehicleId, failed = true)
            } else {
                // 旧会话的失败同样要撤掉"执行中"和点击时的乐观状态，否则同账号重登后
                // （VIN 不变）新会话会一直看到"正在执行"，按钮被 preflight 挡到 TTL。
                abandonMirror(vehicleId)
            }
            ControlCompletionResult.Failed(failure)
        }
    }

    /** 确定没送达：计数后回到队列，交给 Worker 在网络恢复时补发。 */
    private suspend fun retryOrQueue(
        pendingId: Long,
        vehicleId: String,
        label: String,
        failure: ControlFailure,
        issuedAtMs: Long,
        allowed: Boolean,
        onRetry: ((Long, String) -> Unit)?,
    ): ControlCompletionResult {
        val exhausted = queue.markRetry(pendingId)
        val retryRow = queue.find(pendingId)
        if (retryRow?.status == ControlQueueStatus.EXPIRED) {
            if (allowed) {
                finish("排队已过期，未下发", vehicleId, failed = true)
            } else {
                abandonMirror(vehicleId)
            }
            // 过期不是“执行失败”，但 Worker 也不能再把这条行当成可重试任务。
            return ControlCompletionResult.Ignored(
                reason = "指令已过期，未下发",
                workAction = ControlCompletionResult.WorkAction.FAILURE,
            )
        }
        if (exhausted) {
            if (allowed) {
                events?.recordBestEffort(
                    pendingId,
                    vehicleId,
                    label,
                    ControlEventOutcome.FAILED,
                    atMs = issuedAtMs,
                )
                finish(failure.userMessage, vehicleId, failed = true)
            } else {
                abandonMirror(vehicleId)
            }
            return ControlCompletionResult.Failed(failure)
        }
        if (!allowed) {
            queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
            abandonMirror(vehicleId)
            return ControlCompletionResult.Ignored("会话已切换，本次控车未补发")
        }

        val ttlMs = retryRow?.let {
            (it.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(1L)
        } ?: ControlCommandTtl.ttlMs(label)
        ignoreFailure { mirror.queue(label, vehicleId, ttlMs = ttlMs) }
        // inline 需要自己再排一条 Work；Worker 靠 WorkManager 的 Result.retry。
        onRetry?.invoke(pendingId, label)
        ignoreFailure { surfaceNotifier.refresh() }
        return ControlCompletionResult.Queued("「$label」已排队，网络恢复后自动补发。")
    }

    private suspend fun sentWithoutProof(
        pendingId: Long,
        vehicleId: String,
        label: String,
        issuedAtMs: Long,
        allowed: Boolean,
    ): ControlCompletionResult {
        val message = "「$label」已发送，无法确认执行"
        queue.markFinished(pendingId, ControlQueueStatus.UNVERIFIED)
        if (allowed) {
            events?.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.UNCONFIRMED,
                atMs = issuedAtMs,
            )
            finish(message, vehicleId)
        } else {
            abandonMirror(vehicleId)
        }
        return ControlCompletionResult.Sent(message)
    }

    private suspend fun finish(message: String?, vehicleId: String, failed: Boolean = false) {
        ignoreFailure { mirror.finish(message, vehicleId, failed) }
        ignoreFailure { surfaceNotifier.refresh() }
    }

    /**
     * 会话已切换：结果不能展示到新会话，但"执行中"与点击时的乐观状态必须撤掉——
     * 否则新会话会一直显示旧车那条指令的"未上锁"，直到 TTL 过期。
     * 用 failed = true 的 finish 且不带文案：一次清掉相位 + effect，不弹失败横幅。
     */
    private suspend fun abandonMirror(vehicleId: String) {
        finish(null, vehicleId, failed = true)
    }
}

/**
 * 共享终态：UI 只取 [toOutcome]；Worker 只取 [workAction]。
 * 两者共用同一个结果，不再允许“首页成功但 Worker 又重试一次”之类的漂移。
 */
sealed interface ControlCompletionResult {
    val workAction: WorkAction

    fun toOutcome(): ControlOutcome

    enum class WorkAction { SUCCESS, RETRY, FAILURE }

    data object Confirmed : ControlCompletionResult {
        override val workAction = WorkAction.SUCCESS
        override fun toOutcome(): ControlOutcome = ControlOutcome.Completed
    }

    data class Sent(val message: String) : ControlCompletionResult {
        override val workAction = WorkAction.SUCCESS
        override fun toOutcome(): ControlOutcome = ControlOutcome.Sent(message)
    }

    data class Unconfirmed(val reason: UnconfirmedReason) : ControlCompletionResult {
        override val workAction = WorkAction.SUCCESS
        override fun toOutcome(): ControlOutcome = ControlOutcome.Unconfirmed(reason)
    }

    data class Queued(val message: String) : ControlCompletionResult {
        override val workAction = WorkAction.RETRY
        override fun toOutcome(): ControlOutcome = ControlOutcome.Queued(message)
    }

    data class Failed(val failure: ControlFailure) : ControlCompletionResult {
        override val workAction = WorkAction.FAILURE
        override fun toOutcome(): ControlOutcome = ControlOutcome.Failed(failure)
    }

    data class Ignored(
        val reason: String,
        override val workAction: WorkAction = WorkAction.SUCCESS,
    ) : ControlCompletionResult {
        override fun toOutcome(): ControlOutcome = ControlOutcome.Ignored(reason)
    }
}
