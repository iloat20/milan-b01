package com.milan.b01.data

import com.milan.b01.protocol.CommandKey

/**
 * 控车队列的硬 TTL。
 *
 * 车规场景下，“离线时点了解锁/后备箱”不能无限期地等网络恢复再补发：用户当时是否
 * 在车边、是否仍希望这个动作发生，几分钟后就无法证明。TTL 是**发送闸门**，不是
 * 界面上的“已排队”文案计时：
 *
 * - 敏感动作（解锁、后备箱、开窗通风、解锁充电枪、关哨兵）只给 2 分钟；
 * - 安全方向动作（上锁、关窗）可以放宽到 30 分钟；
 * - 空调/充电/鸣笛给 10 分钟或 5 分钟，避免用户离开后车况自行变化；
 * - 未知/新指令按 5 分钟保守处理。
 *
 * 这些窗口只是客户端硬上限，不能替代车端/云端的指令有效期与二次授权。
 */
object ControlCommandTtl {

    const val SENSITIVE_TTL_MS = 2L * 60 * 1000
    const val SAFE_DIRECTION_TTL_MS = 30L * 60 * 1000
    const val CLIMATE_TTL_MS = 10L * 60 * 1000
    const val DEFAULT_TTL_MS = 5L * 60 * 1000

    fun expiresAt(commandLabel: String, enqueuedAtMs: Long): Long = enqueuedAtMs + ttlMs(commandLabel)

    fun expiresAt(key: CommandKey, enqueuedAtMs: Long): Long = enqueuedAtMs + ttlMs(key)

    fun ttlMs(commandLabel: String): Long = ttlMs(CommandKey.parse(commandLabel))

    /**
     * 指令 → 硬 TTL。
     *
     * 穷举 when：新增指令时必须显式归类，而不是落进 `else` 拿保守默认值——
     * 一条“解锁”被误归到 30 分钟的默认窗口，就等于允许离线补发半小时前的开门动作。
     */
    fun ttlMs(key: CommandKey): Long = when (key) {
        CommandKey.Static.UNLOCK,
        CommandKey.Static.TRUNK_OPEN,
        CommandKey.Static.TRUNK_CLOSE,
        CommandKey.Static.WINDOW_VENT,
        CommandKey.Static.WINDOW_HALF,
        CommandKey.Static.CHARGE_GUN_UNLOCK,
        CommandKey.Static.SENTRY_OFF,
        -> SENSITIVE_TTL_MS

        CommandKey.Static.LOCK,
        CommandKey.Static.WINDOW_CLOSE,
        -> SAFE_DIRECTION_TTL_MS

        CommandKey.Static.AC_ON,
        CommandKey.Static.AC_OFF,
        CommandKey.Static.QUICK_COOL,
        CommandKey.Static.QUICK_HEAT,
        CommandKey.Static.QUICK_VENT,
        CommandKey.Static.DEFROST,
        CommandKey.Static.AIR_REFRESH,
        CommandKey.Static.BATTERY_PREHEAT_ON,
        CommandKey.Static.BATTERY_PREHEAT_OFF,
        CommandKey.Static.CHARGE_START,
        CommandKey.Static.CHARGE_STOP,
        -> CLIMATE_TTL_MS

        // 参数化的精确空调不在静态表里，但属于座舱舒适动作，给同一个 10 分钟窗口。
        is CommandKey.Climate -> CLIMATE_TTL_MS

        // 开哨兵与关哨兵不对称：开启哨兵不增加任何物理可进入面，晚几分钟生效无害，
        // 所以留在默认窗口；关闭哨兵才是会降低防护的动作，按 SENSITIVE 收紧。
        CommandKey.Static.HONK,
        CommandKey.Static.SHADE_OPEN,
        CommandKey.Static.SHADE_CLOSE,
        CommandKey.Static.SENTRY_ON,
        -> DEFAULT_TTL_MS

        // 旧版本留下、当前指令表不认识的指令：保守默认。
        is CommandKey.Legacy -> DEFAULT_TTL_MS
    }
}
