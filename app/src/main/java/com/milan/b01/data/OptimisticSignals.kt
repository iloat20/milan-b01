package com.milan.b01.data

import com.milan.b01.data.StatusMapper.WINDOW_PERCENT_KEYS
import com.milan.b01.data.StatusMapper.WINDOW_STATUS_KEYS
import com.milan.b01.protocol.ClimateMode
import com.milan.b01.protocol.ClimateSpec
import com.milan.b01.protocol.CommandKey

/**
 * 指令 → 乐观信号补丁。
 *
 * 和 [ControlEffects]（翻展示字段）互补：这里只写 `signals`，因为 AC/车窗/遮阳帘等
 * 消费者读的是信号字典，不是结构字段。
 *
 * 写成对 [CommandKey] 的穷举 when：以前是 `when (label) { ... else -> null }`，
 * 新增一条指令如果忘了在这里登记，界面就会在控车成功后原地不动，
 * 而编译器不会提醒——那是最难定位的一类“看起来像网络慢”的 bug。
 */
object OptimisticSignals {

    /** 没有可乐观改写的信号时返回 null，调用方原样返回。 */
    fun of(key: CommandKey): Map<String, String>? = when (key) {
        is CommandKey.Climate -> of(key.spec)

        CommandKey.Static.WINDOW_VENT -> windows(percent = "15")

        CommandKey.Static.WINDOW_HALF -> windows(percent = "50")

        CommandKey.Static.WINDOW_CLOSE -> windows(percent = "0", open = false)

        CommandKey.Static.SENTRY_ON -> mapOf("sentryMode" to "1")

        CommandKey.Static.SENTRY_OFF -> mapOf("sentryMode" to "0")

        CommandKey.Static.AC_ON,
        CommandKey.Static.QUICK_COOL,
        CommandKey.Static.QUICK_HEAT,
        CommandKey.Static.QUICK_VENT,
        -> mapOf("acSwitch" to "1")

        CommandKey.Static.AC_OFF -> mapOf("acSwitch" to "0")

        // 除霜：拉起空调并把风量推到最大；除味写命名值 out/nohotcold
        // （[StatusMapper.climate] 只认符号值，写数字 0 会变未知）。
        CommandKey.Static.DEFROST -> mapOf(
            "acSwitch" to "1",
            "windshieldDefrost" to "1",
            "acAirVolume" to "5",
        )

        CommandKey.Static.AIR_REFRESH -> mapOf(
            "acSwitch" to "1",
            "recirculationMode" to "out",
            "climateMode" to "nohotcold",
        )

        // 遮阳帘只有全开/全关两档：乐观值直接写 100/0，与 1724 的 0..100 语义一致。
        CommandKey.Static.SHADE_OPEN -> mapOf("roofOpening" to "100")

        CommandKey.Static.SHADE_CLOSE -> mapOf("roofOpening" to "0")

        CommandKey.Static.BATTERY_PREHEAT_ON -> mapOf("batteryThermalRequest" to "4")

        CommandKey.Static.BATTERY_PREHEAT_OFF -> mapOf("batteryThermalRequest" to "0")

        CommandKey.Static.TRUNK_OPEN -> mapOf("bbcmBackDoorStatus" to "1")

        CommandKey.Static.TRUNK_CLOSE -> mapOf("bbcmBackDoorStatus" to "0")

        CommandKey.Static.CHARGE_START -> mapOf("chargeState" to "${ChargeState.CHARGING}")

        CommandKey.Static.CHARGE_STOP -> mapOf("chargeState" to "${ChargeState.IDLE}")

        CommandKey.Static.LOCK -> mapOf("driverDoorLockStatus" to "1")

        CommandKey.Static.UNLOCK -> mapOf("driverDoorLockStatus" to "0")

        // 鸣笛（瞬时）与充电枪解锁（不一定上报）没有可乐观改写的信号。
        CommandKey.Static.HONK,
        CommandKey.Static.CHARGE_GUN_UNLOCK,
        -> null

        // 旧版本留下、当前指令表不认识的指令：不改任何信号。
        is CommandKey.Legacy -> null
    }

    /**
     * 精确设定空调：把整套座舱参数写成用户刚选的值，避免界面先跳回旧温度。
     *
     * 通风模式下写明外循环、非通风写明内循环；只有 AUTO 才写 `auto` 操作模式。
     */
    private fun of(spec: ClimateSpec): Map<String, String> = mapOf(
        "acSwitch" to "1",
        "acSetting" to "${spec.temperatureC}",
        "acAirVolume" to "${spec.fanLevel}",
        "climateMode" to when (spec.mode) {
            ClimateMode.COOL -> "cold"
            ClimateMode.HEAT -> "hot"
            ClimateMode.AUTO, ClimateMode.VENT -> "nohotcold"
        },
        "acOperateMode" to if (spec.mode == ClimateMode.AUTO) "auto" else "manual",
        "recirculationMode" to if (spec.mode == ClimateMode.VENT) "out" else "in",
    )

    /**
     * 四窗开关 + 推定百分比。
     *
     * 车端只回报开/关，百分比由本地下发值推定：通风=15%、半开=50%、
     * 全关时把百分比一并写 0，否则残留的旧百分比会让“已关闭”被判成开着。
     */
    private fun windows(percent: String, open: Boolean = true): Map<String, String> = WINDOW_STATUS_KEYS.associateWith { if (open) "1" else "0" } +
        WINDOW_PERCENT_KEYS.associateWith { percent }
}
