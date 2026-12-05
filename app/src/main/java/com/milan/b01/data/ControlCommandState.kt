package com.milan.b01.data

/**
 * 控车指令的显式状态机。
 *
 * 以前状态只是 `ControlQueueStatus` 的字符串常量散落在 DAO 条件里：能跑，但没人能
 * 一眼回答“这条指令现在到底处在哪一步、下一步允许去哪”。这里把数据库里的存储值
 * 提升成一个枚举，并配一张迁移表；[ControlQueue] 在每次写终态前都过一遍这张表，
 * 非法迁移会被拒绝并留日志，而不是靠 SQL 条件“碰巧”挡住。
 *
 * 设计上仍然保留 [ControlQueueStatus] 作为 SQL 契约：数据库里的字符串一个都没改，
 * 老版本行、Room 迁移、跨进程读取都不受影响。
 */
enum class ControlCommandState(val storage: String) {
    /** 已落库，等 Worker/前台服务领取。 */
    QUEUED(ControlQueueStatus.PENDING),

    /** 已被某个入口 claim，正在下发。 */
    SENDING(ControlQueueStatus.RUNNING),

    /** 平台已受理，但车端还没证明执行。 */
    SENT(ControlQueueStatus.SENT_UNCONFIRMED),

    /** 收到平台/网关的明确成功回执。 */
    CONFIRMED(ControlQueueStatus.SUCCEEDED),

    /** 没有成功回执，但遥测证明目标状态发生了变化。 */
    CONFIRMED_BY_TELEMETRY(ControlQueueStatus.EXECUTED),

    /** 不知道发没发出去，等遥测裁决。 */
    UNCONFIRMED(ControlQueueStatus.UNCERTAIN),

    /** 确定没有送达/被拒绝，可以重试或结束。 */
    FAILED(ControlQueueStatus.FAILED),

    /** 已发出，但该动作没有可对照遥测，无法证明。 */
    UNVERIFIED(ControlQueueStatus.UNVERIFIED),

    /** 会话/车辆切换等确定不该再发。 */
    CANCELLED(ControlQueueStatus.CANCELLED),

    /** 排队超过硬 TTL，从未下发。 */
    EXPIRED(ControlQueueStatus.EXPIRED);

    /**
     * 正常流程的终态。`FAILED/UNVERIFIED` 仍允许被迟到的网关确认纠正为成功，
     * 其余终态（已成功/已取消/已过期）不再迁移。
     */
    val terminal: Boolean get() = this in TERMINAL

    companion object {
        private val TERMINAL = setOf(
            CONFIRMED,
            CONFIRMED_BY_TELEMETRY,
            FAILED,
            UNVERIFIED,
            CANCELLED,
            EXPIRED,
        )

        /** 老数据里的未知字符串返回 null：兼容优先，不把一条历史行判成非法。 */
        fun of(storage: String?): ControlCommandState? =
            values().firstOrNull { it.storage == storage }
    }
}

/**
 * 状态迁移表。
 *
 * 只描述“允许”，不描述“应该”：调用方仍要结合会话/车辆/TTL 决定要不要迁移。
 * 这里多一道拒绝，是为了让“已过期行被迟到回执写成 SUCCEEDED”这类错误在日志里
 * 有明确的名字，而不是只看到 DAO 返回 0。
 */
object ControlCommandTransitions {

    private val allowed: Map<ControlCommandState, Set<ControlCommandState>> = mapOf(
        ControlCommandState.QUEUED to setOf(
            ControlCommandState.SENDING,
            ControlCommandState.FAILED,
            ControlCommandState.CANCELLED,
            ControlCommandState.EXPIRED,
        ),
        // RUNNING 可以回到 QUEUED：只有“确定没送达”的重试才会走这里。
        ControlCommandState.SENDING to setOf(
            ControlCommandState.CONFIRMED,
            ControlCommandState.CONFIRMED_BY_TELEMETRY,
            ControlCommandState.SENT,
            ControlCommandState.UNCONFIRMED,
            ControlCommandState.FAILED,
            ControlCommandState.UNVERIFIED,
            ControlCommandState.CANCELLED,
            ControlCommandState.QUEUED,
            // 历史/测试里存在“另一条路径已判定过期”的迟到写入；保留它，
            // 但真正的过期入口仍是只改 PENDING 的 expireIfPending。
            ControlCommandState.EXPIRED,
        ),
        // 已发出待确认/结果未知都只能被遥测裁决或收口，不能再回到发送。
        // 迟到的网关确认是更强证据：平台已经证明执行，必须允许纠正为 CONFIRMED。
        ControlCommandState.SENT to setOf(
            ControlCommandState.CONFIRMED,
            ControlCommandState.CONFIRMED_BY_TELEMETRY,
            ControlCommandState.FAILED,
            ControlCommandState.UNVERIFIED,
            ControlCommandState.CANCELLED,
        ),
        ControlCommandState.UNCONFIRMED to setOf(
            ControlCommandState.CONFIRMED,
            ControlCommandState.CONFIRMED_BY_TELEMETRY,
            ControlCommandState.FAILED,
            ControlCommandState.UNVERIFIED,
            ControlCommandState.CANCELLED,
        ),
        // “确定没送达/无证据”不是终局事实：重试耗尽后仍可能收到迟到的网关确认。
        // 允许纠正为成功，避免事件账本已记成功、队列行却永远停在 FAILED 的分叉。
        // CANCELLED/EXPIRED 不在此列：它们代表“从未允许下发”，不能被迟到回执翻案。
        ControlCommandState.FAILED to setOf(
            ControlCommandState.CONFIRMED,
            ControlCommandState.CONFIRMED_BY_TELEMETRY,
        ),
        ControlCommandState.UNVERIFIED to setOf(
            ControlCommandState.CONFIRMED,
            ControlCommandState.CONFIRMED_BY_TELEMETRY,
        ),
    )

    fun isAllowed(from: ControlCommandState, to: ControlCommandState): Boolean =
        to in allowed[from].orEmpty()

    /**
     * @return null 表示允许；否则返回 `FROM -> TO`，调用方直接写日志。
     * 未知历史值（null）按允许处理，避免升级后被一张旧表卡死。
     */
    fun violation(fromStorage: String, toStorage: String): String? {
        val from = ControlCommandState.of(fromStorage) ?: return null
        val to = ControlCommandState.of(toStorage) ?: return null
        return if (isAllowed(from, to)) null else "${from.name} -> ${to.name}"
    }
}
