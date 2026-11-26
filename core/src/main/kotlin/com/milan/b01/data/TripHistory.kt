package com.milan.b01.data

/**
 * 一次行驶（行程）：由连续上升的里程表采样切分出来。
 *
 * 数据全部来自本地车况采样，不依赖服务端是否提供行程接口：
 * - 里程取相邻采样里 `odometerKm` 的增量；
 * - SOC 下降只作为采样事实保留，不折算成电量或百公里电耗。
 *   车端能耗必须来自服务端统计；本地没有充电枪计量，也没有逐段电量字段。
 */
data class Trip(
    val vin: String,
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    val socDrop: Double,
    /** 表显续航的下降（采样事实）；没有连续续航采样时为 null，不按 SOC 反推。 */
    val rangeDropKm: Double? = null,
    /** 行程内是否有超过 45 分钟的空档；空档期间的距离可能被少算。 */
    val sampledContinuously: Boolean = true,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * 行程重建。
 *
 * 阈值都刻意宽松：后台采样最小间隔 15 分钟，深度睡眠时可能几小时一条，
 * 判"同一段行程"不能按固定间隔，只能按"里程表是否继续增长 + 中间没有充电"。
 */
object TripBuilder {

    /** 里程表按 0.1 km 上报，小于这个的增量当作分辨率抖动。 */
    private const val MIN_STEP_KM = 0.1

    /** 采样间隔超过 3 小时就断开，避免把两次出行拼成一段。 */
    private const val MAX_GAP_MS = 3 * 60 * 60_000L

    /** 超过 45 分钟没有采样，标记为"不连续"。 */
    private const val CONTIGUOUS_GAP_MS = 45 * 60_000L

    /** 不足 0.8 km 的片段（挪车、地库找位）不进列表。 */
    private const val MIN_TRIP_KM = 0.8

    fun build(samples: List<SampleView>): List<Trip> {
        val ordered = samples.sortedBy { it.atMs }
        if (ordered.size < 2) return emptyList()
        val vin = ordered.first().vin
        val out = ArrayList<Trip>()

        var start: SampleView? = null
        var last: SampleView? = null
        var distanceKm = 0.0
        var socDrop = 0.0
        var continuous = true

        fun flush(end: SampleView?) {
            val s = start
            if (s != null && end != null && distanceKm >= MIN_TRIP_KM) {
                val startRange = s.rangeKm
                val endRange = end.rangeKm
                val rangeDrop = if (startRange != null && endRange != null) {
                    (startRange - endRange).coerceAtLeast(0.0)
                } else {
                    null
                }
                out += Trip(
                    vin = vin,
                    startMs = s.atMs,
                    endMs = end.atMs,
                    distanceKm = distanceKm,
                    socDrop = socDrop.coerceAtLeast(0.0),
                    rangeDropKm = rangeDrop,
                    sampledContinuously = continuous,
                )
            }
            start = null
            last = null
            distanceKm = 0.0
            socDrop = 0.0
            continuous = true
        }

        var prev = ordered.first()
        for (index in 1 until ordered.size) {
            val cur = ordered[index]
            val gapMs = cur.atMs - prev.atMs
            // 接口属性没有稳定 getter，不能依赖智能转换。
            val prevOdo = prev.odometerKm
            val curOdo = cur.odometerKm
            val stepKm = if (prevOdo != null && curOdo != null) {
                curOdo - prevOdo
            } else {
                null
            }
            val moving = stepKm != null && stepKm >= MIN_STEP_KM &&
                gapMs in 1..MAX_GAP_MS &&
                !prev.charging && !cur.charging

            if (moving) {
                if (start == null) start = prev
                distanceKm += stepKm
                if (gapMs > CONTIGUOUS_GAP_MS) continuous = false
                val drop = prev.soc - cur.soc
                if (drop > 0) socDrop += drop
                last = cur
            } else {
                flush(last)
            }
            prev = cur
        }
        flush(last)

        return out.sortedByDescending { it.startMs }
    }
}
