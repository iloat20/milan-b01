package com.milan.b01.data

/** 控车操作对能耗的影响类别。只有这两类会被能耗页统计，其余操作只进事件表备查。 */
enum class ControlEnergyKind {
    CLIMATE,
    SENTRY,
    OTHER,
    ;

    companion object {
        /** 指令名来自 [com.milan.b01.protocol.ControlCommands] 的 label。 */
        fun of(commandType: String): ControlEnergyKind = when {
            commandType.contains("空调") ||
                commandType.contains("降温") ||
                commandType.contains("升温") ||
                // 前挡除霜/换气除味也走热管理，不能落 OTHER 被能耗统计漏掉。
                commandType.contains("前挡除霜") ||
                commandType.contains("换气除味") ||
                // “车窗通风”只是开窗，不是空调；只有“极速通风”才属于热管理。
                commandType.contains("极速通风") -> CLIMATE

            commandType.contains("哨兵") -> SENTRY

            else -> OTHER
        }
    }
}

/** 事件终态：确认执行 / 可能执行但未确认 / 确定失败。 */
object ControlEventOutcome {
    const val CONFIRMED = "CONFIRMED"
    const val UNCONFIRMED = "UNCONFIRMED"
    const val FAILED = "FAILED"
}

/**
 * 一条控车事件的可读视图（纯数据，不依赖 Room）。
 *
 * `atMs` 是结案时刻；`pendingId` 与 `pending_control.id` 一一对应，用来在裁决后覆盖同一条事件，
 * 而不是把"未确认"和"已确认"记成两次操作。
 */
data class ControlEventView(
    val pendingId: Long,
    val commandType: String,
    val energyKind: ControlEnergyKind,
    val outcome: String,
    val atMs: Long,
)
