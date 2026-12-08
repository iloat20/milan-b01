package com.milan.b01.ui.control

import com.milan.b01.data.ControlTargetOutcome
import com.milan.b01.data.ControlTargetPhase
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState

/**
 * 控车反馈的界面相位。
 *
 * 首页、小组件、磁贴都从这里取词，避免三处各写一套：
 * 一个说“成功”、一个说“失败”，真实语义却是“未确认”。
 */
enum class ControlFeedbackPhase {
    /** Worker 已经开始下发。 */
    RUNNING,

    /** 已落库入队，Worker 还没被系统调度起来。 */
    QUEUED,

    /** 请求可能已发出，但结果未知（进程被杀/协程取消）。 */
    UNCERTAIN,

    /** 确定发出过，但车辆没回报执行结果。 */
    UNCONFIRMED,

    /** 确认窗口耗尽，遥测明确显示目标状态没变。 */
    VERIFICATION_FAILED,

    /** 确认窗口耗尽，但这条指令没有可对照的遥测。 */
    VERIFICATION_UNVERIFIED,

    /** 多目标里一部分已确认、一部分未确认/未下发。 */
    PARTIAL,

    /** 多目标全部确认。 */
    CONFIRMED,

    /** 明确失败（网络/密码/业务拒绝）。 */
    FAILED,

    /** 排队、被忽略等非失败提示。 */
    INFO,
}

/**
 * 一条控车反馈的结构化描述。
 *
 * [targets] 预留给多目标批量指令：每个目标一条结果，界面允许“部分成功”，
 * 不把整条指令折叠成一个总状态。
 *
 * [startedAtMs] 是展示层派生字段：指令进入当前相位的本机时刻，只用于算等待时长分级，
 * 不参与因果证据；缺失（0L）时文案按第一档处理，不拿 `now − 0` 误判成超时。
 */
data class ControlFeedback(
    val phase: ControlFeedbackPhase,
    val label: String? = null,
    val message: String? = null,
    val reason: UnconfirmedReason? = null,
    val extraCount: Int = 0,
    val targets: List<ControlTargetOutcome> = emptyList(),
    val startedAtMs: Long = 0L,
) {
    /** 磁贴只展示“仍在进行”的控车相位，避免一条旧的失败提示长期占据副标题。 */
    val isTilePhase: Boolean
        get() = phase == ControlFeedbackPhase.RUNNING ||
            phase == ControlFeedbackPhase.QUEUED ||
            phase == ControlFeedbackPhase.UNCERTAIN ||
            phase == ControlFeedbackPhase.UNCONFIRMED ||
            phase == ControlFeedbackPhase.PARTIAL

    /** 4 段进度环阶段：由相位纯推导，供首页/小组件同一套进度口径。 */
    val stage: ControlStage
        get() = when (phase) {
            ControlFeedbackPhase.QUEUED -> ControlStage.QUEUED

            ControlFeedbackPhase.RUNNING -> ControlStage.DISPATCHING

            ControlFeedbackPhase.UNCERTAIN,
            ControlFeedbackPhase.UNCONFIRMED,
            -> ControlStage.AWAITING

            ControlFeedbackPhase.CONFIRMED -> ControlStage.DONE

            ControlFeedbackPhase.PARTIAL ->
                if (targets.all { it.phase == ControlTargetPhase.CONFIRMED }) {
                    ControlStage.DONE
                } else {
                    ControlStage.AWAITING
                }

            ControlFeedbackPhase.FAILED,
            ControlFeedbackPhase.VERIFICATION_FAILED,
            ControlFeedbackPhase.VERIFICATION_UNVERIFIED,
            -> ControlStage.FAILED

            ControlFeedbackPhase.INFO -> ControlStage.IDLE
        }
}

/**
 * 单条/多目标反馈的统一工厂。
 *
 * 优先级与 [StatusMirror] 的写入顺序一致：执行中 > 已排队 > 结果未知 > 待确认 > 结果文案。
 */
fun controlFeedback(
    running: String? = null,
    queued: String? = null,
    uncertain: String? = null,
    verification: VerificationState? = null,
    extraCount: Int = 0,
    message: String? = null,
    failed: Boolean = false,
    label: String? = null,
    targets: List<ControlTargetOutcome> = emptyList(),
    startedAtMs: Long = 0L,
): ControlFeedback? {
    if (targets.isNotEmpty()) {
        return targetFeedback(label = label ?: verification?.label ?: "", targets = targets, extraCount = extraCount)
    }
    return when {
        running != null -> ControlFeedback(
            ControlFeedbackPhase.RUNNING,
            label = running,
            startedAtMs = startedAtMs,
        )

        queued != null -> ControlFeedback(ControlFeedbackPhase.QUEUED, label = queued)

        uncertain != null -> ControlFeedback(ControlFeedbackPhase.UNCERTAIN, label = uncertain)

        verification != null -> ControlFeedback(
            phase = when (verification.phase) {
                VerificationPhase.WAITING -> ControlFeedbackPhase.UNCONFIRMED
                VerificationPhase.FAILED -> ControlFeedbackPhase.VERIFICATION_FAILED
                VerificationPhase.UNVERIFIED -> ControlFeedbackPhase.VERIFICATION_UNVERIFIED
            },
            label = verification.label,
            reason = verification.reason,
            extraCount = extraCount,
            startedAtMs = verification.sinceMs,
        )

        extraCount > 0 -> ControlFeedback(
            phase = ControlFeedbackPhase.UNCONFIRMED,
            extraCount = extraCount,
        )

        !message.isNullOrBlank() -> ControlFeedback(
            phase = if (failed) ControlFeedbackPhase.FAILED else ControlFeedbackPhase.INFO,
            message = message,
        )

        else -> null
    }
}

/** 小组件/磁贴读取的同一份反馈；优先级由 [controlFeedback] 统一。 */
fun StatusSnapshot.controlFeedback(): ControlFeedback? = controlFeedback(
    running = pendingLabel,
    queued = queuedLabel,
    uncertain = uncertainLabel,
    verification = verification,
    extraCount = verificationExtraCount,
    message = controlMessage,
    failed = controlFailed,
    startedAtMs = pendingAtMs.takeIf { pendingLabel != null } ?: verification?.sinceMs ?: 0L,
)

/** 把一个待确认记录转成反馈；首页文案适配层用。 */
fun verificationFeedback(verification: VerificationState): ControlFeedback = controlFeedback(verification = verification) ?: ControlFeedback(
    phase = ControlFeedbackPhase.UNCONFIRMED,
    label = verification.label,
    reason = verification.reason,
    startedAtMs = verification.sinceMs,
)

/**
 * 多目标汇总：每个目标一条结果，允许“目标 A 已确认、目标 B 待确认、目标 C 未下发”。
 *
 * 批量控车接入时，把每个目标的回执用 [com.milan.b01.data.toTargetOutcome] 映射后传进来，
 * 首页/小组件/磁贴会自动按同一套文案渲染。
 */
fun targetFeedback(
    label: String,
    targets: List<ControlTargetOutcome>,
    extraCount: Int = 0,
): ControlFeedback {
    val confirmed = targets.count { it.phase == ControlTargetPhase.CONFIRMED }
    val failed = targets.count {
        it.phase == ControlTargetPhase.FAILED || it.phase == ControlTargetPhase.NOT_SENT
    }
    val phase = when {
        targets.isEmpty() -> ControlFeedbackPhase.INFO
        confirmed == targets.size -> ControlFeedbackPhase.CONFIRMED
        failed == targets.size -> ControlFeedbackPhase.FAILED
        confirmed > 0 || failed > 0 -> ControlFeedbackPhase.PARTIAL
        else -> ControlFeedbackPhase.UNCONFIRMED
    }
    return ControlFeedback(
        phase = phase,
        label = label,
        extraCount = extraCount,
        targets = targets,
    )
}

/** 首页顶部提示条：只承载“失败/排队/结果未知”，不承载待确认卡片。 */
data class ControlBanner(
    val message: String,
    val failed: Boolean,
    val autoDismiss: Boolean,
    /** “结果确认中”是真实状态，不能点一下就消失；其它提示可以。 */
    val dismissible: Boolean = true,
)

/** 首页持久提示卡：待确认/部分成功/结果未知。 */
data class ControlNotice(
    val title: String,
    val description: String,
    val actionLabel: String,
    /** true=刷新车况；false=知道了（撤掉终态卡）。 */
    val refresh: Boolean,
    val emphasized: Boolean,
    /** 是否提供重试/复核入口（复用既有“刷新车况”按钮，不新造状态机）。 */
    val canRetry: Boolean = refresh,
)
