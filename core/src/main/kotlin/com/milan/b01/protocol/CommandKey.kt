package com.milan.b01.protocol

/**
 * 指令的身份。
 *
 * 此前身份就是 [ControlCommand.label] 这段文案：代码里到处是 `byLabel("解锁充电枪")`，
 * 文案改一个字，查表就悄悄返回 null，按钮变成不可用，编译期没有任何提示。
 *
 * 现在身份是一个类型：
 * - 静态指令是 [Static]，代码里引用枚举项，写错直接编译失败；
 * - 精确空调没有固定条目（温度 × 风量 × 模式），身份就是它的参数 [Climate]；
 * - 持久化数据里出现、但当前指令表不认识的指令（旧版本改过名后的残留）是 [Legacy]，保留原文。
 *
 * label 仍是持久化与跨进程传递用的编码；[parse] 是从编码还原身份的唯一入口。
 */
sealed interface CommandKey {
    enum class Static : CommandKey {
        LOCK,
        UNLOCK,
        HONK,
        TRUNK_OPEN,
        TRUNK_CLOSE,
        WINDOW_CLOSE,
        WINDOW_VENT,
        WINDOW_HALF,
        AC_ON,
        AC_OFF,
        QUICK_COOL,
        QUICK_HEAT,
        QUICK_VENT,
        DEFROST,
        AIR_REFRESH,
        SHADE_OPEN,
        SHADE_CLOSE,
        BATTERY_PREHEAT_ON,
        BATTERY_PREHEAT_OFF,
        SENTRY_ON,
        SENTRY_OFF,
        CHARGE_START,
        CHARGE_STOP,
        CHARGE_GUN_UNLOCK,
    }

    data class Climate(val spec: ClimateSpec) : CommandKey

    data class Legacy(val label: String) : CommandKey

    companion object {
        fun parse(label: String): CommandKey = ControlCommands.byLabel(label)?.key
            ?: ControlCommands.climateSpec(label)?.let(::Climate)
            ?: Legacy(label)
    }

    /**
     * 身份 → 用户可见文案（= 持久化编码）。
     *
     * 只在**需要展示或落库**时读它；比较、分支、查表一律用身份本身。
     * [Legacy] 原样返回，保证旧数据往返不变形。
     */
    val wireLabel: String
        get() = when (this) {
            is Static -> ControlCommands[this].label
            is Climate -> ControlCommands.climate(spec).label
            is Legacy -> this.label
        }
}
