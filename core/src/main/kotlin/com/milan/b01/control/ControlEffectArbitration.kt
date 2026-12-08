package com.milan.b01.control

/**
 * 乐观 effect 与一帧真实遥测之间的仲裁（纯内核，不读时钟、不碰持久化）。
 *
 * 规则（P0-1 / P0-2）：
 *
 * - 绑定了队列行 id（[Effect.boundId] > 0）的 effect，在 TTL 内**不被任何遥测覆盖**，
 *   直到该指令收到终态（失败/取消立即清 effect）或 TTL 到期；TTL 到期后交还真实遥测。
 * - 没有绑定 id（老数据 / 测试替身）的 effect 保留旧的时间比较：只覆盖不晚于自己的遥测。
 * - TTL 锚点是指令下发时刻 `issuedAtMs`，不是 effect 写入时刻，也不是 ack 到达时刻。
 *
 * 为什么绑定指令后不再比遥测时间：指令已下发、车端尚未执行（车辆唤醒中，30 秒才 ack）
 * 期间回报的遥测采集时间可能晚于 issued，但它并没有看见本次控车结果；按时间比较会把
 * 刚翻过去的目标态盖回旧值，界面出现“目标态 → 原态 → 目标态”的回跳。车机时钟快/慢
 * 几分钟也不影响这条结论：锁定期内根本不参与采集时间比较。
 */
object ControlEffectArbitration {

    /** 一条展示 effect 对当前遥测的归属与时效事实。 */
    data class Effect(
        /** effect 绑定的队列行 id；0 表示老数据 / 无 id 的兼容路径。 */
        val boundId: Long,
        /** effect 的语义锚点与 TTL 起点（指令下发时刻 issuedAtMs）。 */
        val issuedAtMs: Long,
        /** 当前墙钟。 */
        val nowMs: Long,
        /** effect TTL。 */
        val ttlMs: Long,
    )

    /** 一帧遥测的可比较事实。 */
    data class Telemetry(
        /** min(服务端采集, 本机接收)；0 表示时间缺失，按兼容策略放行。 */
        val dataAtMs: Long,
        /** 遥测是否属于同一台车。 */
        val sameVin: Boolean,
    )

    /** effect 是否仍在 TTL 内。时间戳在未来视为不可信，直接判过期。 */
    fun isFresh(effect: Effect): Boolean =
        effect.issuedAtMs > 0L &&
            effect.nowMs >= effect.issuedAtMs &&
            effect.nowMs - effect.issuedAtMs <= effect.ttlMs

    /**
     * 遥测是否允许盖掉 effect。
     *
     * @return true = 遥测赢（交还真实遥测）；false = effect 保留（继续展示目标态）。
     */
    fun telemetryWins(effect: Effect, telemetry: Telemetry): Boolean {
        if (!telemetry.sameVin) return true
        // 绑定了指令 id 的新路径：TTL 内任何遥测都不覆盖；过期才交还遥测。
        if (effect.boundId > 0L) {
            if (!isFresh(effect)) return true
            return false
        }
        // 未绑定 id（老数据/测试替身）：保留旧的时间比较规则；时间缺失时按兼容策略保留 effect。
        if (effect.issuedAtMs <= 0L || telemetry.dataAtMs <= 0L) return false
        return effect.issuedAtMs < telemetry.dataAtMs
    }
}
