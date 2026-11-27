package com.milan.b01.data

import com.milan.b01.protocol.ControlCommands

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

    fun expiresAt(commandLabel: String, enqueuedAtMs: Long): Long =
        enqueuedAtMs + ttlMs(commandLabel)

    fun ttlMs(commandLabel: String): Long = when {
        // 参数化的空调/座椅指令不在静态表里，但都属于座舱舒适动作，给同一个 10 分钟窗口。
        ControlCommands.climateSpec(commandLabel) != null -> CLIMATE_TTL_MS
        ControlCommands.seatSpec(commandLabel) != null -> CLIMATE_TTL_MS
        commandLabel in SENSITIVE -> SENSITIVE_TTL_MS
        commandLabel in SAFE_DIRECTION -> SAFE_DIRECTION_TTL_MS
        commandLabel in CLIMATE -> CLIMATE_TTL_MS
        else -> DEFAULT_TTL_MS
    }

    private val SENSITIVE = setOf("解锁", "开后备箱", "关后备箱", "车窗通风", "解锁充电枪", "关哨兵")
    private val SAFE_DIRECTION = setOf("上锁", "车窗全关")
    private val CLIMATE = setOf(
        "开空调",
        "关空调",
        "极速降温",
        "极速升温",
        "极速通风",
        "开始充电",
        "停止充电",
    )
}
