package com.milan.b01.data

import com.milan.b01.protocol.CommandKey

/**
 * 一条指令对“可回读展示字段”的乐观影响。
 *
 * 以前这份映射有两份：`StatusOptimism` 改 `VehicleStatus` 的 locked/chargeState，
 * `StatusSnapshotStore.applyEffect` 改桌面快照的 window/ac/trunk/sentry。两边各写一个 `when`，
 * 新增一条指令时很容易只改一处，首页和小组件就会看到不同的“目标状态”。
 *
 * 现在只有这里定义字段映射；信号补丁仍由 [StatusMapper.optimisticSignals] 负责，
 * 两者按同一条 label 组合，但不再重复维护“哪些指令会翻哪个字段”。
 */
data class ControlEffect(
    val locked: Boolean? = null,
    val chargeState: Int? = null,
    val charging: Boolean? = null,
    val windowOpen: Boolean? = null,
    val acOn: Boolean? = null,
    val trunkOpen: Boolean? = null,
    val sentryOn: Boolean? = null,
) {
    /** 是否有可写入 [StatusSnapshot] 的字段；只有信号变化的指令不算展示字段。 */
    val hasSnapshotField: Boolean
        get() = locked != null || chargeState != null || charging != null ||
            windowOpen != null || acOn != null || trunkOpen != null || sentryOn != null
}

object ControlEffects {

    /**
     * 指令 → 目标字段；没有可回读状态的指令返回 null。
     *
     * 瞬间动作（鸣笛/找车/解锁充电枪）不在这里：它们翻不出任何字段，写 effect 只会
     * 留下一条永远无法被新遥测校准的“幽灵状态”。
     *
     * 穷举 when：新增 [CommandKey.Static] 项时必须显式回答“它翻哪个字段”，
     * 不能靠 `else -> null` 蒙混过去——那正是少改一处就出现幽灵状态的地方。
     * 精确空调只翻信号（见 [StatusMapper.optimisticSignals]），不改展示字段。
     */
    fun of(key: CommandKey): ControlEffect? = when (key) {
        CommandKey.Static.WINDOW_VENT, CommandKey.Static.WINDOW_HALF -> ControlEffect(windowOpen = true)

        CommandKey.Static.WINDOW_CLOSE -> ControlEffect(windowOpen = false)

        CommandKey.Static.SENTRY_ON -> ControlEffect(sentryOn = true)

        CommandKey.Static.SENTRY_OFF -> ControlEffect(sentryOn = false)

        CommandKey.Static.AC_ON,
        CommandKey.Static.QUICK_COOL,
        CommandKey.Static.QUICK_HEAT,
        CommandKey.Static.QUICK_VENT,
        CommandKey.Static.DEFROST,
        CommandKey.Static.AIR_REFRESH,
        -> ControlEffect(acOn = true)

        CommandKey.Static.AC_OFF -> ControlEffect(acOn = false)

        CommandKey.Static.TRUNK_OPEN -> ControlEffect(trunkOpen = true)

        CommandKey.Static.TRUNK_CLOSE -> ControlEffect(trunkOpen = false)

        CommandKey.Static.CHARGE_START -> ControlEffect(charging = true, chargeState = ChargeState.CHARGING)

        CommandKey.Static.CHARGE_STOP -> ControlEffect(charging = false, chargeState = ChargeState.IDLE)

        CommandKey.Static.LOCK -> ControlEffect(locked = true)

        CommandKey.Static.UNLOCK -> ControlEffect(locked = false)

        // 遮阳帘/电池预热没有展示字段（只有 signals 消费者），effect 为空。
        CommandKey.Static.SHADE_OPEN,
        CommandKey.Static.SHADE_CLOSE,
        CommandKey.Static.BATTERY_PREHEAT_ON,
        CommandKey.Static.BATTERY_PREHEAT_OFF,
        // 瞬间动作：没有可回读状态。
        CommandKey.Static.HONK,
        CommandKey.Static.CHARGE_GUN_UNLOCK,
        -> null

        is CommandKey.Climate -> null

        is CommandKey.Legacy -> null
    }

    fun of(label: String): ControlEffect? = of(CommandKey.parse(label))

    /** 把效果套到展示快照上；null 效果或字段都没变时返回原对象。 */
    fun applyTo(snapshot: StatusSnapshot, label: String): StatusSnapshot {
        val effect = of(label) ?: return snapshot
        return snapshot.copy(
            locked = effect.locked ?: snapshot.locked,
            chargeState = effect.chargeState ?: snapshot.chargeState,
            charging = effect.charging ?: snapshot.charging,
            windowOpen = effect.windowOpen ?: snapshot.windowOpen,
            acOn = effect.acOn ?: snapshot.acOn,
            trunkOpen = effect.trunkOpen ?: snapshot.trunkOpen,
            sentryOn = effect.sentryOn ?: snapshot.sentryOn,
        )
    }
}
