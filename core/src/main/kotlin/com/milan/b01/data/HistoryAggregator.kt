package com.milan.b01.data

/**
 * 数据页一次刷新所需的全部本地统计。
 *
 * 数据页只需要本地充电会话、自上次充电与里程；逐段行程已从数据页删除，
 * 不再在每次刷新时对整窗口做 TripBuilder 分段（那会为没有 UI 出口的列表反复计算）。
 * Trip 模型与 trip_samples 表仍保留为历史兼容层，供后续需要时显式重建。
 *
 * 类型放在 :core 而不是 :app：它只有纯数据，聚合器要产出它，而聚合器必须能独立编译与测试。
 */
data class HistorySnapshot(
    val sessions: List<ChargeSession>,
    val sinceCharge: SinceCharge?,
    val mileageKm: Double?,
    /** 统计窗口内的控车事件；用于在能耗页回答"这些电是在哪些远程操作期间用掉的"。 */
    val controlEvents: List<ControlEventView> = emptyList(),
)

/**
 * 由原始采样聚合出数据页统计（纯函数，不碰数据库）。
 *
 * 抽出来的目的有两个：
 * 1. 守恒律测试可以直接喂合成 fixture，不必起 Room；
 * 2. 「查询窗口取多宽」只有一处实现——[queryFrom] 与 [aggregate] 用的是同一套窗口常量。
 *
 * 现在它是 :core 的公开 API（:app 的 `HistoryRepository` 调它）。原先 `internal` 只因为
 * 它躺在 app 模块里；跨模块后 `internal` 会挡住 :app，所以改为 public 并留这段注释。
 */
object HistoryAggregator {

    private const val DAY_MS = 86_400_000L

    /** "自上次充电以来"统计的回看窗口。 */
    private const val CHARGE_CYCLE_WINDOW_DAYS = 30

    /** 充电会话重建时的窗口回看余量。 */
    private const val SESSION_LOOKBACK_MS = 12 * 60 * 60_000L

    /**
     * 一次查询要取的起始时间。
     *
     * 取「数据窗口」与「充电周期窗口」中更宽者，再往前留 12 小时会话回看余量：
     * 跨窗口边界的充电会话需要它前面的起始 SOC，否则首段会话会被截成"从半程开始充"。
     */
    fun queryFrom(days: Int, nowMs: Long): Long {
        val since = nowMs - days * DAY_MS
        val cycleSince = nowMs - CHARGE_CYCLE_WINDOW_DAYS * DAY_MS
        return minOf(since - SESSION_LOOKBACK_MS, cycleSince)
    }

    /**
     * 聚合。[samples] 需覆盖 [queryFrom] 起的时间（一次查询的结果），
     * 窗口切片在函数内完成，避免调用方各切一份。
     */
    fun aggregate(
        samples: List<SampleView>,
        days: Int,
        nowMs: Long,
        vin: String = "",
        controlEvents: List<ControlEventView> = emptyList(),
    ): HistorySnapshot {
        val since = nowMs - days * DAY_MS
        val cycleSince = nowMs - CHARGE_CYCLE_WINDOW_DAYS * DAY_MS
        val sampleVin = vin.ifBlank { samples.firstOrNull()?.vin.orEmpty() }

        // 数据窗口切片与充电周期切片共用同一份原始采样，不再各自回表。
        val window = samples.filter { it.atMs >= since }
        val allSessions = ChargeSessionBuilder.build(samples)
        // 充电记录按“结束时间”入窗：跨窗口边界开始、窗口内结束的会话整段保留，
        // 避免用户看到一条被截断的充电记录却没有任何标注。
        val sessions = allSessions
            .filter { it.endMs >= since }
            .map { it.copy(vin = sampleVin) }
        val mileage = mileageOf(window)
        // 充电周期统计固定看 30 天，与数据窗口 days 解耦。
        // 必须把 queryFrom 的 12 小时回看采样也交给会话重建：跨窗口边界开始的那次充电
        // 需要它之前的起始 SOC，否则会被截成“从半程开始充”，进而把“自上次充电”算错。
        // 边界上的充电会话允许 startMs 在窗口外，只要它在窗口内结束；
        // 但用 endMs 过滤，避免把 30 天前就结束的旧会话当成当前基点。
        val cycleSessions = allSessions.filter { it.endMs >= cycleSince }

        return HistorySnapshot(
            sessions = sessions,
            // 复用已建好的会话，ChargeCycleBuilder 内部不再重建一遍。
            sinceCharge = ChargeCycleBuilder.build(samples, cycleSessions, nowMs),
            mileageKm = mileage,
            controlEvents = controlEvents.filter { it.atMs >= since },
        )
    }

    /** 采样覆盖区间内的里程增量（拿不到足够样本时返回 null）。 */
    private fun mileageOf(samples: List<SampleView>): Double? {
        val odometers = samples.mapNotNull { it.odometerKm }
        if (odometers.size < 2) return null
        val delta = odometers.last() - odometers.first()
        return if (delta >= 0) delta else null
    }
}
