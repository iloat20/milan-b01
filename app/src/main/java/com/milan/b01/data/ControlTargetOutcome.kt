package com.milan.b01.data

/** 多目标控车（例如四个座椅位置）里，单个目标的执行结果。 */
enum class ControlTargetPhase {
    /** 遥测或网关确认已执行。 */
    CONFIRMED,

    /** 已发出/已受理，但没拿到执行证据。 */
    UNCONFIRMED,

    /** 确定没有下发（网络未建立、未登录等），可以补发。 */
    NOT_SENT,

    /** 车辆/平台明确拒绝，或执行失败。 */
    FAILED,
}

/**
 * 一条多目标指令里某个目标的结果。
 *
 * 参考 App 的座椅控制允许“主驾成功、副驾未确认、后排不支持”，
 * 因此界面不能把整条指令折叠成一个总的成功/失败。
 */
data class ControlTargetOutcome(
    val target: String,
    val phase: ControlTargetPhase,
    /** 失败时的可行动文案；成功/待确认时为 null。 */
    val detail: String? = null,
)

/** 把单条回执映射成某个目标的终态；NOT_DELIVERED 单独区分，便于提示“未下发、可重试”。 */
fun ControlReceipt.toTargetOutcome(target: String): ControlTargetOutcome = when (this) {
    is ControlReceipt.Confirmed -> ControlTargetOutcome(target, ControlTargetPhase.CONFIRMED)

    is ControlReceipt.AcceptedUnconfirmed ->
        ControlTargetOutcome(target, ControlTargetPhase.UNCONFIRMED)

    is ControlReceipt.Failed -> ControlTargetOutcome(
        target = target,
        phase = if (failure.kind == ControlFailureKind.NOT_DELIVERED) {
            ControlTargetPhase.NOT_SENT
        } else {
            ControlTargetPhase.FAILED
        },
        detail = failure.userMessage,
    )
}
