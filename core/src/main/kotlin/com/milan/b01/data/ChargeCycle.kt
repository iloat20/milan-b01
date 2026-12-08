package com.milan.b01.data

import kotlin.math.abs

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
        val base = candidates.lastOrNull() ?: return fallbackSinceCharge(ordered, chargingNow)

        val baseIndex = ordered.indexOfLast { it.atMs <= base.endMs }
        if (baseIndex < 0) return fallbackSinceCharge(ordered, chargingNow)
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

        // 会话能被重建，但基线采样恰好没有里程时，仍试着从原始 charging 采样里拿一条里程。
        if (distanceKm == null) return fallbackSinceCharge(ordered, chargingNow)

        return SinceCharge(
            chargedAtMs = base.endMs,
            distanceKm = distanceKm,
            socFrom = base.endSoc,
            socTo = endSample.soc,
            chargingNow = chargingNow,
            sampledAtMs = endSample.atMs,
        )
    }

    /**
     * 会话重建失败时的兜底：只要本地存过任意一条 charging 采样，就能给出近似值。
     *
     * 采样很稀疏，用户可能只在充电中打开过一次 App：SOC 只涨了不到 0.5%，
     * `ChargeSessionBuilder` 会丢掉这段（不足一次完整充电），但“上次充电后开了多少”
     * 仍然可以从这条 charging 采样的里程表算到当前。基线取该段最后一条 charging
     * 采样（最接近充电结束），不是第一度采样。
     *
     * 当前正在充电且之前没有已结束的充电段时，没有“上次充电”的基点；
     * 此时从本次充电起点给出 0 km，表示本次充电周期还没有产生行驶，而不是伪造旧周期。
     */
    private fun fallbackSinceCharge(
        ordered: List<SampleView>,
        chargingNow: Boolean,
    ): SinceCharge? {
        if (ordered.isEmpty()) return null
        val blockStarts = buildList {
            ordered.forEachIndexed { index, sample ->
                if (sample.charging && (index == 0 || !ordered[index - 1].charging)) add(index)
            }
        }
        val endIndex = if (chargingNow) blockStarts.lastOrNull() ?: return null else ordered.lastIndex
        val baseBlock = if (chargingNow) {
            blockStarts.dropLast(1).lastOrNull()
        } else {
            blockStarts.lastOrNull()
        }
        // 一条 charging 采样都没有，或当前这次充电是本地唯一一段：
        // 还可能是“App 整夜没开、但 SOC 在驻车期间大幅上升”的充电，用 SOC 跳变再识别一次。
        if (baseBlock == null) {
            val inferred = inferredSinceCharge(ordered, endIndex, chargingNow)
            if (inferred != null) return inferred
            // 当前正在充电、但本地没有上一段可用基线时，本次充电的起点就是此刻的
            // 唯一事实：从它到现在还没行驶，显示 0 比显示 -- 更诚实，也让用户
            // 知道采样已经生效。拔枪后若仍无上一段，才继续返回 null。
            if (!chargingNow) return null
            val start = ordered[endIndex]
            return SinceCharge(
                chargedAtMs = start.atMs,
                distanceKm = 0.0,
                socFrom = start.soc,
                socTo = start.soc,
                chargingNow = true,
                sampledAtMs = start.atMs,
            )
        }

        var baseIndex = baseBlock
        while (baseIndex + 1 < endIndex && ordered[baseIndex + 1].charging) baseIndex++
        val base = ordered[baseIndex]
        val end = ordered[endIndex]
        val baseOdo = base.odometerKm
        val endOdo = end.odometerKm
        val distanceKm = if (baseOdo != null && endOdo != null) {
            (endOdo - baseOdo).takeIf { it >= 0.0 }
        } else {
            null
        }
        // 有 charging 段但首尾恰好没报里程时，先试着用驻车 SOC 跳变找回基线；
        // 找不到也要保留这个周期，distanceKm 用 null 交给界面显示占位符。
        if (distanceKm == null) {
            inferredSinceCharge(ordered, endIndex, chargingNow)?.let { return it }
        }
        return SinceCharge(
            chargedAtMs = base.atMs,
            distanceKm = distanceKm,
            socFrom = base.soc,
            socTo = end.soc,
            chargingNow = chargingNow,
            sampledAtMs = end.atMs,
        )
    }

    /**
     * 连 charging 状态都没采到时的最后兜底：识别“驻车期间 SOC 大幅上升”。
     *
     * 夜里充电时 App 可能被系统冻结，一条 charging 采样都没有；但充电前、充电后
     * 各有一条普通采样，且**里程表没动**（车一直停着）——这正是充电的指纹。
     * 只认同时满足以下条件的相邻采样，宁可返回空也不猜：
     * - SOC 上升至少 5 个百分点；
     * - 两条采样间隔不超过 48 小时；
     * - 两条采样的里程表相差不超过 1 km（排除“开车去充电”造成的里程混入）。
     *
     * 基线取跳变前的那条采样：车在充电期间没动，它的里程就是充电结束时的里程。
     */
    private fun inferredSinceCharge(
        ordered: List<SampleView>,
        endIndex: Int,
        chargingNow: Boolean,
    ): SinceCharge? {
        var baseIndex = -1
        for (index in 0 until endIndex) {
            val before = ordered[index]
            val after = ordered[index + 1]
            val beforeOdo = before.odometerKm ?: continue
            val afterOdo = after.odometerKm ?: continue
            if (after.soc - before.soc < INFERRED_MIN_GAIN_SOC) continue
            if (after.atMs - before.atMs > INFERRED_MAX_GAP_MS) continue
            if (abs(afterOdo - beforeOdo) > INFERRED_MAX_PARKED_KM) continue
            baseIndex = index
        }
        if (baseIndex < 0) return null
        val base = ordered[baseIndex]
        val end = ordered[endIndex]
        val baseOdo = base.odometerKm ?: return null
        val endOdo = end.odometerKm ?: return null
        val distanceKm = (endOdo - baseOdo).takeIf { it >= 0.0 } ?: return null
        return SinceCharge(
            chargedAtMs = base.atMs,
            distanceKm = distanceKm,
            socFrom = base.soc,
            socTo = end.soc,
            chargingNow = chargingNow,
            sampledAtMs = end.atMs,
        )
    }

    private const val INFERRED_MIN_GAIN_SOC = 5.0
    private const val INFERRED_MAX_GAP_MS = 48 * 60 * 60_000L
    private const val INFERRED_MAX_PARKED_KM = 1.0
}
