package com.milan.b01.data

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
     */
    fun of(label: String): ControlEffect? = when (label) {
        "车窗通风", "车窗半开" -> ControlEffect(windowOpen = true)
        "车窗全关" -> ControlEffect(windowOpen = false)
        "开哨兵" -> ControlEffect(sentryOn = true)
        "关哨兵" -> ControlEffect(sentryOn = false)
        "开空调", "极速降温", "极速升温", "极速通风", "前挡除霜", "换气除味" ->
            ControlEffect(acOn = true)
        "关空调" -> ControlEffect(acOn = false)
        "开后备箱" -> ControlEffect(trunkOpen = true)
        "关后备箱" -> ControlEffect(trunkOpen = false)
        "开始充电" -> ControlEffect(charging = true, chargeState = ChargeState.CHARGING)
        "停止充电" -> ControlEffect(charging = false, chargeState = ChargeState.IDLE)
        "上锁" -> ControlEffect(locked = true)
        "解锁" -> ControlEffect(locked = false)
        else -> null
    }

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
