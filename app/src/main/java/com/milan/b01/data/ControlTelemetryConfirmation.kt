package com.milan.b01.data

/**
 * 控车受理后的遥测佐证能力。
 *
 * `data` 只定义契约：怎么读车况、怎么把结论交回。什么算“这条指令真的生效了”
 * 属于裁决规则（`domain.ControlAdjudication`），由上层实现并通过工厂注入，
 * 避免数据层反向依赖 domain。
 */
interface ControlTelemetryConfirmation {
    suspend fun confirm(
        commandLabel: String,
        issuedAtMs: Long,
        preState: String?,
    ): ControlReceipt?
}

fun interface ControlTelemetryConfirmationFactory {
    fun create(loadStatus: suspend () -> VehicleStatus, budgetMs: Long): ControlTelemetryConfirmation
}
