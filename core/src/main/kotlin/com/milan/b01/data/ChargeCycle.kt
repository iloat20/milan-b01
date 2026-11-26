package com.milan.b01.data

/**
 * "自上次充电以来"的采样摘要：从最近一次已结束充电的结束点，到当前采样为止，
 * 行驶了多少公里、SOC 如何变化。
 *
 * 与 [Trip] 的区别：Trip 是"一次出行"，这里是一个**充电周期**，包含期间所有出行以及驻车。
 * 这里只保留里程表增量与 SOC 两个采样事实，不把 SOC 跌幅折算成电量或电耗：
 * 本地没有充电枪计量，服务端也没有"该充电周期用了多少电"的逐周期字段。
 */
data class SinceCharge(
    val chargedAtMs: Long,
    /** 充电结束后到当前采样的里程增量；里程表缺失时为 null。 */
    val distanceKm: Double?,
    val socFrom: Double,
    val socTo: Double,
    /** 当前是否正在充电（此时基点是"上一次"已结束的充电）。 */
    val chargingNow: Boolean,
    val sampledAtMs: Long,
) {
    val durationMs: Long get() = (sampledAtMs - chargedAtMs).coerceAtLeast(0L)

    /** 充电后一直没动车；里程数据缺失时不能把“不知道”当成“没动”。 */
    val idleOnly: Boolean get() = distanceKm != null && distanceKm < 1.0
}

/**
 * 由采样重建"自上次充电以来"的摘要。
 *
 * 只用首尾两个采样点做差：里程表增量 + SOC 变化，比逐段行程求和更不容易漏项。
 */
object ChargeCycleBuilder {

    fun build(
        samples: List<SampleView>,
        nowMs: Long = System.currentTimeMillis(),
    ): SinceCharge? = build(samples, ChargeSessionBuilder.build(samples), nowMs)

    /**
     * 复用已建好的充电会话的重载：数据页一次刷新里会话只重建一遍，不再为"自上次充电"重复扫一遍采样。
     */
    fun build(
        samples: List<SampleView>,
        sessions: List<ChargeSession>,
        nowMs: Long = System.currentTimeMillis(),
    ): SinceCharge? {
        val ordered = samples.sortedBy { it.atMs }
        if (ordered.size < 2) return null
        val last = ordered.last()
        val chargingNow = last.charging

        // 正在充电时，最后这一次会话还没结束。不能简单地 `dropLast(1)`：
        // 采样断档时最后一条会话可能不是当前这次（甚至列表为空），误删会把
        // 真正已结束的会话当掉，导致“自上次充电”恒为 0。
        val sortedSessions = sessions.sortedBy { it.startMs }
        val currentSession = if (chargingNow) {
            sortedSessions.lastOrNull { it.startMs <= last.atMs && it.endMs >= last.atMs }
        } else {
            null
        }
        val candidates = if (currentSession == null) sortedSessions else sortedSessions - currentSession
        val base = candidates.lastOrNull() ?: return null

        val baseIndex = ordered.indexOfLast { it.atMs <= base.endMs }
        if (baseIndex < 0) return null
        val baseSample = ordered[baseIndex]

        // 充电中时，统计终点应停在本次充电开始的那一刻：
        // 电流把 SOC 往上抬，用“当前 SOC”做差会把充入的电误当成耗电，甚至恒为 0。
        // 即使本次充电只涨了 0.4%、还没形成 ChargeSession，也必须按“末尾这段连续 charging 采样
        // 的起点”停下；否则会退回当前正在上升的 SOC，SOC 差值又变成 0。
        val endSample = if (chargingNow) {
            var firstChargingIndex = ordered.lastIndex
            while (firstChargingIndex > 0 && ordered[firstChargingIndex - 1].charging) {
                firstChargingIndex--
            }
            ordered[firstChargingIndex]
        } else {
            last
        }

        // 接口属性没有稳定 getter，不能依赖智能转换，先取到局部变量。
        val baseOdo = baseSample.odometerKm
        val endOdo = endSample.odometerKm
        val distanceKm = if (baseOdo != null && endOdo != null) {
            (endOdo - baseOdo).takeIf { it >= 0.0 }
        } else {
            null
        }

        return SinceCharge(
            chargedAtMs = base.endMs,
            distanceKm = distanceKm,
            socFrom = base.endSoc,
            socTo = endSample.soc,
            chargingNow = chargingNow,
            sampledAtMs = endSample.atMs,
        )
    }
}
