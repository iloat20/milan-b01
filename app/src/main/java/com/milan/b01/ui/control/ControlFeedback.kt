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
 */
data class ControlFeedback(
    val phase: ControlFeedbackPhase,
    val label: String? = null,
    val message: String? = null,
    val reason: UnconfirmedReason? = null,
    val extraCount: Int = 0,
    val targets: List<ControlTargetOutcome> = emptyList(),
) {
    /**
     * 磁贴只展示“仍在进行”的控车相位，避免一条旧的失败提示长期占据副标题。
     * 执行中保留给磁贴自己的转圈/“…中”渲染，不在这里出词。
     */
    val isTilePhase: Boolean
        get() = phase == ControlFeedbackPhase.QUEUED ||
            phase == ControlFeedbackPhase.UNCERTAIN ||
            phase == ControlFeedbackPhase.UNCONFIRMED ||
            phase == ControlFeedbackPhase.PARTIAL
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
): ControlFeedback? {
    if (targets.isNotEmpty()) {
        return targetFeedback(label = label ?: verification?.label ?: "", targets = targets, extraCount = extraCount)
    }
    return when {
        running != null -> ControlFeedback(ControlFeedbackPhase.RUNNING, label = running)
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
)

/** 把一个待确认记录转成反馈；首页文案适配层用。 */
fun verificationFeedback(verification: VerificationState): ControlFeedback =
    controlFeedback(verification = verification) ?: ControlFeedback(
        phase = ControlFeedbackPhase.UNCONFIRMED,
        label = verification.label,
        reason = verification.reason,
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
)

/**
 * 三处共用的文案渲染。
 *
 * 这里只输出“词”，不碰 UI：首页取 [banner]/[notice]，小组件取 [widgetStatus]，
 * 磁贴取 [tileSubtitle]。任何一处想改口径，只改这里。
 */
object ControlFeedbackCopy {

    /** 磁贴副标题空间有限，排队态统一用这一个短词。 */
    const val TILE_QUEUED = "已排队"

    fun banner(feedback: ControlFeedback?): ControlBanner? {
        val f = feedback ?: return null
        return when (f.phase) {
            ControlFeedbackPhase.FAILED ->
                f.message?.takeIf { it.isNotBlank() }?.let {
                    ControlBanner(message = it, failed = true, autoDismiss = false)
                }

            ControlFeedbackPhase.INFO ->
                f.message?.takeIf { it.isNotBlank() }?.let {
                    ControlBanner(message = it, failed = false, autoDismiss = true)
                }

            ControlFeedbackPhase.QUEUED -> ControlBanner(
                message = if (f.label.isNullOrBlank()) {
                    "控车指令已排队，等待自动下发。"
                } else {
                    "「${f.label}」已排队，等待自动下发。"
                },
                failed = false,
                autoDismiss = true,
            )

            ControlFeedbackPhase.UNCERTAIN -> ControlBanner(
                message = if (f.label.isNullOrBlank()) {
                    "上一条控车结果确认中，请稍后刷新车况。"
                } else {
                    "「${f.label}」结果确认中，请稍后刷新车况。"
                },
                failed = false,
                autoDismiss = false,
                dismissible = false,
            )

            else -> null
        }
    }

    fun notice(feedback: ControlFeedback?): ControlNotice? {
        val f = feedback ?: return null
        val label = f.label?.takeIf { it.isNotBlank() } ?: "控车"
        if (f.targets.isNotEmpty()) return targetNotice(f, label)
        return when (f.phase) {
            ControlFeedbackPhase.UNCERTAIN -> ControlNotice(
                title = "$label：结果确认中",
                description = "指令可能已经发出，App 正在等待车辆状态裁决；在此之前不会重复下发。",
                actionLabel = "刷新车况",
                refresh = true,
                emphasized = false,
            )

            ControlFeedbackPhase.UNCONFIRMED -> waitingNotice(f, label)

            ControlFeedbackPhase.VERIFICATION_FAILED -> ControlNotice(
                title = "$label：未确认生效",
                description = "车辆在 10 分钟窗口内没有回报目标状态。请检查车辆，必要时重新操作。",
                actionLabel = "知道了",
                refresh = false,
                emphasized = false,
            )

            ControlFeedbackPhase.VERIFICATION_UNVERIFIED -> ControlNotice(
                title = "$label：已发出，无法确认",
                description = "该指令没有可对照的车况信号，App 无法证明是否执行。",
                actionLabel = "知道了",
                refresh = false,
                emphasized = false,
            )

            else -> null
        }
    }

    fun widgetStatus(feedback: ControlFeedback?): String? {
        val f = feedback ?: return null
        return when (f.phase) {
            ControlFeedbackPhase.RUNNING ->
                f.label?.let { "$it 中…" } ?: "执行中"

            ControlFeedbackPhase.QUEUED ->
                f.label?.let { "$it 已排队" } ?: TILE_QUEUED

            ControlFeedbackPhase.UNCERTAIN ->
                f.label?.let { "$it 结果确认中" } ?: "结果确认中"

            ControlFeedbackPhase.UNCONFIRMED ->
                targetCompact(f) ?: f.label?.let { "$it 待确认" }
                    ?: f.extraCount.takeIf { it > 0 }?.let { "$it 条待确认" }

            ControlFeedbackPhase.VERIFICATION_FAILED ->
                f.label?.let { "$it 未生效" } ?: "未生效"

            ControlFeedbackPhase.VERIFICATION_UNVERIFIED ->
                f.label?.let { "$it 无法确认" } ?: "无法确认"

            ControlFeedbackPhase.PARTIAL,
            ControlFeedbackPhase.CONFIRMED,
            ControlFeedbackPhase.FAILED,
            -> targetCompact(f) ?: shortMessage(f.message)

            ControlFeedbackPhase.INFO -> shortMessage(f.message)
        }
    }

    fun tileSubtitle(feedback: ControlFeedback?): String? {
        val f = feedback ?: return null
        return when (f.phase) {
            ControlFeedbackPhase.RUNNING -> "执行中"
            ControlFeedbackPhase.QUEUED -> TILE_QUEUED
            ControlFeedbackPhase.UNCERTAIN -> "结果确认中"
            ControlFeedbackPhase.UNCONFIRMED -> targetShort(f) ?: "待确认"
            ControlFeedbackPhase.VERIFICATION_FAILED -> "未生效"
            ControlFeedbackPhase.VERIFICATION_UNVERIFIED -> "无法确认"
            ControlFeedbackPhase.PARTIAL -> targetShort(f) ?: "部分确认"
            ControlFeedbackPhase.CONFIRMED -> "已确认"
            ControlFeedbackPhase.FAILED -> targetShort(f) ?: "未执行"
            ControlFeedbackPhase.INFO -> null
        }
    }

    /** 首页 notice 的多目标正文；每行一个目标，后面跟统一词。 */
    fun targetLines(targets: List<ControlTargetOutcome>): String =
        targets.joinToString("\n") { "${it.target}：${targetText(it.phase)}" }

    fun targetText(phase: ControlTargetPhase): String = when (phase) {
        ControlTargetPhase.CONFIRMED -> "已确认"
        ControlTargetPhase.UNCONFIRMED -> "待确认"
        ControlTargetPhase.NOT_SENT -> "未下发"
        ControlTargetPhase.FAILED -> "未生效"
    }

    /** 小组件一行版：多目标优先给“2/3 已确认”，比逐项铺开更省空间。 */
    private fun targetCompact(feedback: ControlFeedback): String? {
        if (feedback.targets.isEmpty()) return null
        val total = feedback.targets.size
        val confirmed = feedback.targets.count { it.phase == ControlTargetPhase.CONFIRMED }
        val unconfirmed = feedback.targets.count { it.phase == ControlTargetPhase.UNCONFIRMED }
        val notSent = feedback.targets.count { it.phase == ControlTargetPhase.NOT_SENT }
        val failed = feedback.targets.count { it.phase == ControlTargetPhase.FAILED }
        return when {
            confirmed == total -> "$total/$total 已确认"
            failed == total -> "$failed/$total 未生效"
            notSent == total -> "$notSent/$total 未下发"
            confirmed > 0 -> "$confirmed/$total 已确认"
            unconfirmed > 0 && notSent > 0 -> "$unconfirmed 待确认 · $notSent 未下发"
            notSent > 0 -> "$notSent/$total 未下发"
            else -> "$total 项待确认"
        }
    }

    /** 磁贴只留最短的“1/3”或“待确认”。 */
    private fun targetShort(feedback: ControlFeedback): String? {
        if (feedback.targets.isEmpty()) return null
        val total = feedback.targets.size
        val confirmed = feedback.targets.count { it.phase == ControlTargetPhase.CONFIRMED }
        val failed = feedback.targets.count { it.phase == ControlTargetPhase.FAILED }
        val notSent = feedback.targets.count { it.phase == ControlTargetPhase.NOT_SENT }
        return when {
            confirmed == total -> "$total/$total"
            failed == total -> "未生效"
            notSent == total -> "未下发"
            confirmed > 0 -> "$confirmed/$total"
            else -> "$total 项"
        }
    }

    /** 小组件状态行只有一行位置：长文案截到第一个分隔符，最多 8 个字。 */
    fun shortMessage(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val cut = text.indexOfFirst {
            it == '：' || it == ':' || it == '，' || it == ',' || it == '（' || it == '('
        }
        val head = if (cut > 0) text.substring(0, cut) else text
        return if (head.length <= 8) head else head.take(7) + "…"
    }

    private fun waitingNotice(feedback: ControlFeedback, label: String): ControlNotice {
        val extra = feedback.extraCount
        if (feedback.label.isNullOrBlank() && extra > 0) {
            return ControlNotice(
                title = "还有 $extra 条控车指令待确认",
                description = "请先刷新车况，确认这些指令是否生效。",
                actionLabel = "刷新车况",
                refresh = true,
                emphasized = true,
            )
        }
        val body = when (feedback.reason) {
            UnconfirmedReason.NO_RECEIPT_ID ->
                "服务端没有返回回执号，无法查询这条指令的执行结果。请稍后刷新车况，或直接确认车辆状态。"

            else ->
                "指令已被受理，但车辆在轮询窗口内没有回执。App 会在后续车况刷新时自动复核；" +
                    "离开车辆前，请以车况卡或车辆实际状态为准。"
        } + if (extra > 0) "\n另有 $extra 条指令待确认。" else ""
        return ControlNotice(
            title = "$label：已发出，待车辆确认",
            description = body,
            actionLabel = "刷新车况",
            refresh = true,
            emphasized = true,
        )
    }

    private fun targetNotice(feedback: ControlFeedback, label: String): ControlNotice {
        val total = feedback.targets.size
        val confirmed = feedback.targets.count { it.phase == ControlTargetPhase.CONFIRMED }
        val unconfirmed = feedback.targets.count { it.phase == ControlTargetPhase.UNCONFIRMED }
        val notSent = feedback.targets.count { it.phase == ControlTargetPhase.NOT_SENT }
        val lines = targetLines(feedback.targets)
        val advice = when {
            unconfirmed > 0 && notSent > 0 ->
                "还有 $unconfirmed 个目标待车辆确认，$notSent 个未下发；请刷新车况并检查网络。"
            unconfirmed > 0 -> "还有 $unconfirmed 个目标待车辆确认，请刷新车况。"
            notSent > 0 -> "有 $notSent 个目标未下发，请检查网络后重试。"
            confirmed == total -> "车辆状态已确认，无需重复操作。"
            else -> "有目标未生效，请检查车辆后重试。"
        }
        return ControlNotice(
            title = if (confirmed == total) {
                "$label：全部已确认"
            } else {
                "$label：$confirmed/$total 已确认"
            },
            description = "$lines\n$advice",
            actionLabel = if (unconfirmed > 0) "刷新车况" else "知道了",
            refresh = unconfirmed > 0,
            emphasized = unconfirmed > 0,
        )
    }
}
