package com.milan.b01.ui.control

import com.milan.b01.data.ControlTargetOutcome
import com.milan.b01.data.ControlTargetPhase
import com.milan.b01.data.UnconfirmedReason

/**
 * 三处共用的文案渲染。
 *
 * 这里只输出“词”，不碰 UI：首页取 [banner]/[notice]，小组件取 [widgetStatus]，
 * 磁贴取 [tileSubtitle]。任何一处想改口径，只改这里。
 */
object ControlFeedbackCopy {

    /** 磁贴副标题空间有限，排队态统一用这一个短词。 */
    const val TILE_QUEUED = "已排队"

    fun banner(
        feedback: ControlFeedback?,
        nowMs: Long = System.currentTimeMillis(),
    ): ControlBanner? {
        val f = feedback ?: return null
        return when (f.phase) {
            // 在途等待期：首页提示条与小组件一行同词同口径（指令名 + 当前分级词）。
            ControlFeedbackPhase.RUNNING -> ControlBanner(
                message = runningLine(f, nowMs),
                failed = false,
                autoDismiss = false,
                dismissible = false,
            )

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

    fun widgetStatus(
        feedback: ControlFeedback?,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val f = feedback ?: return null
        return when (f.phase) {
            ControlFeedbackPhase.RUNNING -> runningLine(f, nowMs)

            ControlFeedbackPhase.QUEUED ->
                f.label?.let { "$it 已排队" } ?: TILE_QUEUED

            ControlFeedbackPhase.UNCERTAIN ->
                f.label?.let { "$it 结果确认中" } ?: "结果确认中"

            ControlFeedbackPhase.UNCONFIRMED ->
                targetCompact(f) ?: f.label?.let { "$it 未确认" }
                    ?: f.extraCount.takeIf { it > 0 }?.let { "$it 条未确认" }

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

    fun tileSubtitle(
        feedback: ControlFeedback?,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val f = feedback ?: return null
        return when (f.phase) {
            ControlFeedbackPhase.RUNNING ->
                ControlWaitCopy.short(f.waitTier(nowMs) ?: ControlWaitTier.SENDING)

            ControlFeedbackPhase.QUEUED -> TILE_QUEUED

            ControlFeedbackPhase.UNCERTAIN -> "结果确认中"

            ControlFeedbackPhase.UNCONFIRMED ->
                targetShort(f) ?: ControlWaitCopy.short(ControlWaitTier.UNCONFIRMED)

            ControlFeedbackPhase.VERIFICATION_FAILED -> "未生效"

            ControlFeedbackPhase.VERIFICATION_UNVERIFIED -> "无法确认"

            ControlFeedbackPhase.PARTIAL -> targetShort(f) ?: "部分确认"

            ControlFeedbackPhase.CONFIRMED -> "已确认"

            ControlFeedbackPhase.FAILED -> targetShort(f) ?: "未执行"

            ControlFeedbackPhase.INFO -> null
        }
    }

    /** 首页 notice 的多目标正文；每行一个目标，后面跟统一词。 */
    fun targetLines(targets: List<ControlTargetOutcome>): String = targets.joinToString("\n") { "${it.target}：${targetText(it.phase)}" }

    fun targetText(phase: ControlTargetPhase): String = when (phase) {
        ControlTargetPhase.CONFIRMED -> "已确认"
        ControlTargetPhase.UNCONFIRMED -> "未确认"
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
            unconfirmed > 0 && notSent > 0 -> "$unconfirmed 未确认 · $notSent 未下发"
            notSent > 0 -> "$notSent/$total 未下发"
            else -> "$total 项未确认"
        }
    }

    /** 磁贴只留最短的“1/3”或“未确认”。 */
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

    /** 执行中一行：指令名 + 当前等待分级词。 */
    private fun runningLine(f: ControlFeedback, nowMs: Long): String {
        val word = ControlWaitCopy.main(f.waitTier(nowMs) ?: ControlWaitTier.SENDING)
        return f.label?.let { "$it $word" } ?: word
    }

    private fun waitingNotice(feedback: ControlFeedback, label: String): ControlNotice {
        val extra = feedback.extraCount
        if (feedback.label.isNullOrBlank() && extra > 0) {
            return ControlNotice(
                title = "还有 $extra 条控车指令未确认",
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
        } + if (extra > 0) "\n另有 $extra 条指令未确认。" else ""
        return ControlNotice(
            title = "$label：未确认，可能已执行",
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
