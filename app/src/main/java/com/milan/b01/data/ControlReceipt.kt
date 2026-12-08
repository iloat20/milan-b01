package com.milan.b01.data

/**
 * 控车下发的回执。
 *
 * 以前 `sendControl` 返回一句给人看的中文串："车辆尚未回执"和"已完成"同属 String，
 * 调用方没有类型可分辨，只能一律写成功——于是"没确认执行"在界面上变成了"已上锁"。
 * 回执类型把"是否拿到执行证据"变成类型的一部分，让状态机无法把它折叠成成功。
 */
sealed interface ControlReceipt {

    /** 拿到执行证据：网关明确回执，或遥测已匹配目标状态。 */
    data class Confirmed(
        val msgId: String?,
        val state: String,
        val source: ConfirmationSource,
    ) : ControlReceipt

    /** 已受理/已发出，但在确认窗口内没有拿到执行证据。 */
    data class AcceptedUnconfirmed(
        val msgId: String?,
        val reason: UnconfirmedReason,
    ) : ControlReceipt

    /** 失败，且携带可归因、可行动的原因。 */
    data class Failed(val failure: ControlFailure) : ControlReceipt
}

enum class ConfirmationSource {
    /** 网关 `result == "0"`：平台确认执行。 */
    GATEWAY,

    /** 车况遥测已经变成目标状态（目前仅后备箱走这条）。 */
    TELEMETRY,
}

enum class UnconfirmedReason {
    /** 轮询窗口耗尽，车辆未回执。 */
    NO_CONFIRMATION,

    /** 服务端没有返回 msgID，无法查询执行结果。 */
    NO_RECEIPT_ID,
}

/**
 * 唯一的"回执 → 队列终态"映射。
 *
 * 只有 [ControlReceipt.Confirmed] 允许写成功终态；`AcceptedUnconfirmed` 必须落到
 * [ControlQueueStatus.SENT_UNCONFIRMED]，这是本次修复的硬约束。
 */
fun ControlReceipt.toQueueStatus(): String = when (this) {
    is ControlReceipt.Confirmed ->
        if (source == ConfirmationSource.GATEWAY) {
            ControlQueueStatus.SUCCEEDED
        } else {
            ControlQueueStatus.EXECUTED
        }

    is ControlReceipt.AcceptedUnconfirmed -> ControlQueueStatus.SENT_UNCONFIRMED

    is ControlReceipt.Failed -> ControlQueueStatus.FAILED
}
