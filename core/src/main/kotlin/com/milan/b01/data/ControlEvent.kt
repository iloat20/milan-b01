package com.milan.b01.data

/** 控车操作对能耗的影响类别。只有这两类会被能耗页统计，其余操作只进事件表备查。 */
enum class ControlEnergyKind {
    CLIMATE,
    SENTRY,
    OTHER;

    companion object {
        /** 指令名来自 [com.milan.b01.protocol.ControlCommands] 的 label。 */
        fun of(commandType: String): ControlEnergyKind = when {
            commandType.contains("空调") ||
                commandType.contains("降温") ||
                commandType.contains("升温") ||
                // 座椅加热/通风与空调同属座舱热管理，不能只进 OTHER 备查表；
                // 否则能耗页会把一整个冬天的座椅加热当成“没有发生”。
                commandType.contains("座椅加热") ||
                commandType.contains("座椅通风") ||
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

/**
 * 能耗页能展示的控车活动摘要。
 *
 * 只统计 `CLIMATE` / `SENTRY` 且未失败的结案事件；失败的操作没有产生可归因的能耗影响。
 * 已确认与未确认分开计数：未确认不能当成"已经耗了这些电"，但也不能从记录里消失。
 */
data class ControlEventSummary(
    val climateConfirmed: Int = 0,
    val climateUnconfirmed: Int = 0,
    val sentryConfirmed: Int = 0,
    val sentryUnconfirmed: Int = 0,
    val lastAtMs: Long? = null,
) {
    val climateTotal: Int get() = climateConfirmed + climateUnconfirmed
    val sentryTotal: Int get() = sentryConfirmed + sentryUnconfirmed
    val confirmedTotal: Int get() = climateConfirmed + sentryConfirmed
    val unconfirmedTotal: Int get() = climateUnconfirmed + sentryUnconfirmed
    val total: Int get() = climateTotal + sentryTotal
    val hasAny: Boolean get() = total > 0
}

/** 把事件列表收敛成摘要；纯函数，数据页映射与测试共用同一套口径。 */
fun summarizeControlEvents(events: List<ControlEventView>): ControlEventSummary {
    var climateConfirmed = 0
    var climateUnconfirmed = 0
    var sentryConfirmed = 0
    var sentryUnconfirmed = 0
    var lastAtMs: Long? = null
    for (event in events) {
        if (event.outcome == ControlEventOutcome.FAILED) continue
        when (event.energyKind) {
            ControlEnergyKind.CLIMATE ->
                if (event.outcome == ControlEventOutcome.CONFIRMED) {
                    climateConfirmed++
                } else {
                    climateUnconfirmed++
                }

            ControlEnergyKind.SENTRY ->
                if (event.outcome == ControlEventOutcome.CONFIRMED) {
                    sentryConfirmed++
                } else {
                    sentryUnconfirmed++
                }

            ControlEnergyKind.OTHER -> continue
        }
        lastAtMs = maxOf(lastAtMs ?: event.atMs, event.atMs)
    }
    return ControlEventSummary(
        climateConfirmed = climateConfirmed,
        climateUnconfirmed = climateUnconfirmed,
        sentryConfirmed = sentryConfirmed,
        sentryUnconfirmed = sentryUnconfirmed,
        lastAtMs = lastAtMs,
    )
}
