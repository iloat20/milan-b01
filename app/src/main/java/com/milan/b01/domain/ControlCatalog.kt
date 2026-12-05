package com.milan.b01.domain

import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands

/** 一条指令的车辆/账号门禁；没有登记的指令按“可用”处理，保持旧行为。 */
data class ControlCommandSpec(
    val id: String,
    val label: String,
    val requiredAbilities: Set<String> = emptySet(),
    val requiredRights: Set<String> = emptySet(),
    val requiredSignal: String? = null,
    val signalCheck: SignalCheck = SignalCheck.PRESENT,
)

enum class SignalCheck {
    PRESENT,
    NUMERIC,
    INTEGER,
    ;

    fun accepts(raw: String?): Boolean {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return false
        return when (this) {
            PRESENT -> true
            NUMERIC -> text.toDoubleOrNull()?.isFinite() == true
            INTEGER -> text.toIntOrNull() != null
        }
    }
}

sealed interface ControlAvailability {
    data object Allowed : ControlAvailability
    data class Blocked(val reason: ControlBlockReason, val message: String) : ControlAvailability
}

enum class ControlBlockReason {
    MISSING_ABILITY,
    MISSING_RIGHT,
    MISSING_SIGNAL,
}

/**
 * 指令门禁的唯一判定。
 *
 * 顺序很重要：云端明确给过能力/权限时，缺失就是硬拒绝；云端没给（旧账号、旧缓存、
 * 接口裁剪）时回退到信号存在性，不能把“未知”当成“不支持”。车型名不参与判断。
 */
object ControlCatalog {

    private val specs: Map<String, ControlCommandSpec> = listOf(
        ControlCommandSpec(
            id = "240",
            label = "开遮阳帘",
            requiredAbilities = setOf("sunshade", "roof", "sunroof", "sunshade_control"),
            requiredSignal = "roofOpening",
            signalCheck = SignalCheck.NUMERIC,
        ),
        ControlCommandSpec(
            id = "240",
            label = "关遮阳帘",
            requiredAbilities = setOf("sunshade", "roof", "sunroof", "sunshade_control"),
            requiredSignal = "roofOpening",
            signalCheck = SignalCheck.NUMERIC,
        ),
        ControlCommandSpec(
            id = "160",
            label = "开电池预热",
            requiredAbilities = setOf("battery_preheat", "battery_thermal", "ptc", "battery_heating"),
            requiredSignal = "batteryThermalRequest",
            signalCheck = SignalCheck.INTEGER,
        ),
        ControlCommandSpec(
            id = "160",
            label = "关电池预热",
            requiredAbilities = setOf("battery_preheat", "battery_thermal", "ptc", "battery_heating"),
            requiredSignal = "batteryThermalRequest",
            signalCheck = SignalCheck.INTEGER,
        ),
    ).associateBy { it.label }

    fun specFor(command: ControlCommand): ControlCommandSpec? = specs[command.label]

    fun decide(
        vehicle: Vehicle?,
        status: VehicleStatus?,
        command: ControlCommand,
    ): ControlAvailability = decide(vehicle, status, specFor(command))

    internal fun decide(
        vehicle: Vehicle?,
        status: VehicleStatus?,
        spec: ControlCommandSpec?,
    ): ControlAvailability {
        if (spec == null) return ControlAvailability.Allowed

        val capabilities = vehicle?.capabilities
        if (capabilities != null) {
            if (spec.requiredAbilities.isNotEmpty() &&
                capabilities.abilitiesKnown &&
                !capabilities.hasAbility(*spec.requiredAbilities.toTypedArray())
            ) {
                return ControlAvailability.Blocked(
                    ControlBlockReason.MISSING_ABILITY,
                    "当前车辆不支持「${spec.label}」",
                )
            }
            if (spec.requiredRights.isNotEmpty() &&
                capabilities.rightsKnown &&
                !capabilities.hasRight(*spec.requiredRights.toTypedArray())
            ) {
                return ControlAvailability.Blocked(
                    ControlBlockReason.MISSING_RIGHT,
                    "当前账号未授权「${spec.label}」",
                )
            }
        }

        val signal = spec.requiredSignal
        if (signal != null && status != null && !spec.signalCheck.accepts(status.signals[signal])) {
            return ControlAvailability.Blocked(
                ControlBlockReason.MISSING_SIGNAL,
                "车辆未上报「${spec.label}」所需状态",
            )
        }
        return ControlAvailability.Allowed
    }

    /** 系统入口（小组件/磁贴/Worker）只判能力/权限，不拿信号当拒绝理由。 */
    fun blockReason(vehicle: Vehicle, command: ControlCommand): String? =
        (decide(vehicle, null, command) as? ControlAvailability.Blocked)?.message

    /** 给 UI 用的快捷判断；`status == null` 时只看账号/车辆能力。 */
    fun isAllowed(vehicle: Vehicle?, status: VehicleStatus?, label: String): Boolean {
        val command = ControlCommands.byLabel(label) ?: return false
        return decide(vehicle, status, command) is ControlAvailability.Allowed
    }
}
