package com.milan.b01.domain

import com.milan.b01.control.ControlStage
import com.milan.b01.data.ControlCommandTtl
import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureClassifier
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.ControlTimelineBus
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
 * 每一次镜像写入都带 [pendingId]：迟到的旧回执只能清掉自己那条相位，不能清掉新指令的。
 */
class ControlCompletionUseCase(
    private val queue: ControlQueue,
    private val mirror: ControlMirror,
    private val events: ControlEventStore?,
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
    ): ControlCompletionResult {
        ControlTimelineBus.mark(pendingId, label, ControlStage.ACK)
        return when (receipt) {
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
    ): ControlCompletionResult {
        ControlTimelineBus.mark(pendingId, label, ControlStage.ACK)
        return failure(
            pendingId = pendingId,
            vehicleId = vehicleId,
            label = label,
            command = command,
            failure = ControlFailureClassifier.classify(error, label),
            issuedAtMs = issuedAtMs,
            allowed = allowed,
            onRetry = onRetry,
        )
    }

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
            abandonMirror(vehicleId, pendingId)
            return
        }
        if (!moved) {
            // 行已经落终态（成功/失败/过期）：不能再写 UNCONFIRMED，否则事件账本会把
            // 已确认的执行翻成“未知”。镜像仍需撤掉，避免首页残留执行中。
            finish(
                message = null,
                vehicleId = vehicleId,
                pendingId = pendingId,
            )
            return
        }
        events?.recordBestEffort(
            pendingId,
            vehicleId,
            label,
            ControlEventOutcome.UNCONFIRMED,
            atMs = issuedAtMs,
        )
        ignoreFailure { mirror.markUncertain(label, vehicleId, pendingId) }
    }

    private suspend fun confirmed(
        pendingId: Long,
        vehicleId: String,
        label: String,
        receipt: ControlReceipt.Confirmed,
        issuedAtMs: Long,
        allowed: Boolean,
    ): ControlCompletionResult {
        // 迟到确认可以纠正 FAILED/UNVERIFIED/SENT/UNCERTAIN，但不能把已取消/已过期
        // （代表“从未允许下发”）的行翻成成功。已经成功的行允许继续补事件/镜像，
        // 这样“先 UNCONFIRMED 后 CONFIRMED”会覆盖同一条事件，而不是新增一次操作。
        val moved = queue.markFinished(pendingId, receipt.toQueueStatus())
        if (!moved) {
            val status = queue.status(pendingId)
            val alreadyConfirmed = status == ControlQueueStatus.SUCCEEDED ||
                status == ControlQueueStatus.EXECUTED
            if (!alreadyConfirmed) {
                // 行已被取消/过期，不能再写成功事件；但本条的“执行中”相位仍必须撤掉，
                // 否则按钮会一直禁到 TTL（旧会话登出后尤其明显）。
                abandonMirror(vehicleId, pendingId)
                return ControlCompletionResult.Ignored("结果为已取消/已过期，迟到确认已忽略")
            }
        }
        if (allowed) {
            events?.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.CONFIRMED,
                atMs = issuedAtMs,
            )
            // W2：相位 + 目标态 effect 在同一次镜像写入里收口，不再分两次。
            ignoreFailure {
                mirror.settle(
                    message = null,
                    failed = false,
                    effectLabel = label,
                    vin = vehicleId,
                    pendingId = pendingId,
                    issuedAtMs = issuedAtMs,
                )
            }
            ControlTimelineBus.mark(pendingId, label, ControlStage.EFFECT)
            ControlTimelineBus.mark(pendingId, label, ControlStage.VERIFY)
        } else {
            // 旧会话的请求：队列行已结案，镜像里那条"执行中/未上锁"也必须撤掉。
            abandonMirror(vehicleId, pendingId)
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
        // 旧会话（登出/换号/同账号重登）的迟到受理回执：先判守卫，不迁入
        // SENT_UNCONFIRMED 活动态——否则这条行会在 15 分钟未裁决窗口内占住单飞闸门、
        // 挡住新指令。按 failure() 路径条件收口为 CANCELLED；已被别的路径关闭的行不覆盖。
        if (!allowed) {
            queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
            abandonMirror(vehicleId, pendingId)
            return ControlCompletionResult.Unconfirmed(reason)
        }
        val moved = queue.markSentUnconfirmed(pendingId)
        if (moved) {
            events?.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.UNCONFIRMED,
                atMs = issuedAtMs,
            )
            // P3：SentUnconnected 迁移本身已经清掉 queued/running/uncertain 并写入待确认槽位，
            // 一次 edit 收口；不再补第二次 finish（旧实现里那次在 moved 路径上是 no-op 写）。
            ignoreFailure {
                mirror.markSentUnconfirmed(
                    label = label,
                    reason = reason,
                    vin = vehicleId,
                    pendingId = pendingId,
                    issuedAtMs = issuedAtMs,
                )
            }
        } else {
            // 行已落终态：不能被 UNCONFIRMED 回写；只清掉本条在途相位，首页不残留“执行中”。
            finish(
                message = null,
                vehicleId = vehicleId,
                pendingId = pendingId,
            )
        }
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
            // 行可能已经被另一条路径结案（重复回执、取消与回执赛跑）。只有真正把
            // FAILED 写进去，才能再写事件账本/镜像；否则会把已确认的 EXECUTED 翻成失败。
            if (!queue.markFinished(pendingId, ControlQueueStatus.FAILED)) {
                return ControlCompletionResult.Ignored("结果已由另一入口确认")
            }
            if (allowed) {
                events?.recordBestEffort(
                    pendingId,
                    vehicleId,
                    label,
                    ControlEventOutcome.FAILED,
                    atMs = issuedAtMs,
                )
                // W2：失败相位 + 撤掉本条 effect 一次收口。
                ignoreFailure {
                    mirror.settle(
                        message = failure.userMessage,
                        failed = true,
                        effectLabel = null,
                        vin = vehicleId,
                        pendingId = pendingId,
                        issuedAtMs = issuedAtMs,
                    )
                }
                markVerified(pendingId, label)
            } else {
                // 旧会话的失败同样要撤掉"执行中"和点击时的乐观状态，否则同账号重登后
                // （VIN 不变）新会话会一直看到"正在执行"，按钮被 preflight 挡到 TTL。
                abandonMirror(vehicleId, pendingId)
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
        // markRetry 对终态行返回“已离开 PENDING”，但那是成功/取消，不是重试耗尽。
        // 不能在成功行上写 FAILED 事件，否则会把已确认的执行翻成失败。
        if (retryRow?.status == ControlQueueStatus.SUCCEEDED ||
            retryRow?.status == ControlQueueStatus.EXECUTED ||
            retryRow?.status == ControlQueueStatus.UNVERIFIED
        ) {
            return ControlCompletionResult.Ignored("结果已由另一入口确认")
        }
        if (retryRow?.status == ControlQueueStatus.EXPIRED) {
            if (allowed) {
                ignoreFailure {
                    mirror.settle(
                        message = "排队已过期，未下发",
                        failed = true,
                        effectLabel = null,
                        vin = vehicleId,
                        pendingId = pendingId,
                        issuedAtMs = issuedAtMs,
                    )
                }
                markVerified(pendingId, label)
            } else {
                abandonMirror(vehicleId, pendingId)
            }
            // 过期不是“执行失败”，但 Worker 也不能再把这条行当成可重试任务。
            return ControlCompletionResult.Ignored(
                reason = "指令已过期，未下发",
                workAction = ControlCompletionResult.WorkAction.FAILURE,
            )
        }
        if (exhausted) {
            val current = queue.find(pendingId)?.status
            // 重试耗尽只对 PENDING/RUNNING 有意义；若已被取消/过期，或无法写成 FAILED，
            // 就不能再写失败事件。UNCERTAIN/SENT_UNCONFIRMED 可以在这里按“确定没送达”收口。
            if (current != ControlQueueStatus.FAILED &&
                !queue.markFinished(pendingId, ControlQueueStatus.FAILED)
            ) {
                return ControlCompletionResult.Ignored("结果已由另一入口确认")
            }
            if (allowed) {
                events?.recordBestEffort(
                    pendingId,
                    vehicleId,
                    label,
                    ControlEventOutcome.FAILED,
                    atMs = issuedAtMs,
                )
                ignoreFailure {
                    mirror.settle(
                        message = failure.userMessage,
                        failed = true,
                        effectLabel = null,
                        vin = vehicleId,
                        pendingId = pendingId,
                        issuedAtMs = issuedAtMs,
                    )
                }
                markVerified(pendingId, label)
            } else {
                abandonMirror(vehicleId, pendingId)
            }
            return ControlCompletionResult.Failed(failure)
        }
        if (!allowed) {
            queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
            abandonMirror(vehicleId, pendingId)
            return ControlCompletionResult.Ignored("会话已切换，本次控车未补发")
        }

        val ttlMs = retryRow?.let {
            (it.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(1L)
        } ?: ControlCommandTtl.ttlMs(label)
        ignoreFailure { mirror.queue(label, vehicleId, ttlMs, pendingId) }
        // inline 需要自己再排一条 Work；Worker 靠 WorkManager 的 Result.retry。
        onRetry?.invoke(pendingId, label)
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
        // 瞬时动作的“无法确认”不能覆盖已经落下的确定结果（重复回执/迟到回执）。
        if (!queue.markFinished(pendingId, ControlQueueStatus.UNVERIFIED)) {
            return ControlCompletionResult.Ignored("结果已由另一入口确认")
        }
        if (allowed) {
            events?.recordBestEffort(
                pendingId,
                vehicleId,
                label,
                ControlEventOutcome.UNCONFIRMED,
                atMs = issuedAtMs,
            )
            ignoreFailure {
                mirror.settle(
                    message = message,
                    failed = false,
                    effectLabel = null,
                    vin = vehicleId,
                    pendingId = pendingId,
                    issuedAtMs = issuedAtMs,
                )
            }
            markVerified(pendingId, label)
        } else {
            abandonMirror(vehicleId, pendingId)
        }
        return ControlCompletionResult.Sent(message)
    }

    /** 终态收口完成，记一条 VERIFY；时间线只做排查，失败不影响主流程。 */
    private fun markVerified(pendingId: Long, label: String) {
        ControlTimelineBus.mark(pendingId, label, ControlStage.VERIFY)
    }

    private suspend fun finish(
        message: String?,
        vehicleId: String,
        failed: Boolean = false,
        pendingId: Long = 0L,
    ) {
        // 镜像写入自己 commit；桌面/首页由 ControlStateStore 统一通知。
        ignoreFailure {
            mirror.finish(
                message = message,
                vin = vehicleId,
                failed = failed,
                pendingId = pendingId.takeIf { it > 0L },
            )
        }
    }

    /**
     * 会话已切换：结果不能展示到新会话，但"执行中"与点击时的乐观状态必须撤掉——
     * 否则新会话会一直显示旧车那条指令的"未上锁"，直到 TTL 过期。
     * 用 failed = true 的 finish 且不带文案：一次清掉相位 + effect，不弹失败横幅。
     */
    private suspend fun abandonMirror(
        vehicleId: String,
        pendingId: Long,
    ) {
        finish(
            message = null,
            vehicleId = vehicleId,
            failed = true,
            pendingId = pendingId,
        )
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
