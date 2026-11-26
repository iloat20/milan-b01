package com.milan.b01.data

/**
 * 一次完整充电会话（由连续 charging 采样点重建）。
 *
 * 只保留采样能直接证明的 SOC 与时间。充电电量必须来自服务端充电记录
 * （充电枪输出电量）；这里不按 SOC 增量 × 电池容量折算，避免把估算值当计量值。
 */
data class ChargeSession(
    val vin: String,
    val startMs: Long,
    val endMs: Long,
    val startSoc: Double,
    val endSoc: Double,
    /** 结束点来自"很久以后才看到已充满"的采样，时长不可信。 */
    val endSampledLate: Boolean = false,
) {
    val gainSoc: Double get() = endSoc - startSoc
    val durationMs: Long get() = endMs - startMs
}

/**
 * 由采样点重建充电会话。
 *
 * 采样本就稀疏（后台刷新最小 15 分钟，深度睡眠时可能几小时没有一条），
 * 所以判断"是不是同一次充电"靠 **SOC 是否连续上升**，而不是采样间隔：
 *
 * - charging 样本之间 SOC 不下落（允许 0.5% 抖动）→ 视为同一次充电，中间断档不算中断；
 * - SOC 明显回落 → 上一次充电已经结束（车被开走了），另起一次；
 * - 出现非 charging 样本：
 *   - 它的 SOC 比最后一条充电样本高，且相隔不超过 12 小时 → 这是"充满后才发现"，
 *     用它补齐结束 SOC 与结束时间（否则只能记到断档前，电量会严重偏小）；
 *   - 否则以最后一条充电样本收尾。
 *
 * 结果按开始时间倒序；SOC 增量不足 0.5% 的片段丢弃。
 *
 * 不接收电池容量：会话不再产出"估算电量"，容量与 SOC 增量都不足以构成计量。
 */
object ChargeSessionBuilder {

    /** SOC 抖动容差：低于这个回落不算"开走了又充"。 */
    private const val SOC_TOLERANCE = 0.5

    /**
     * 充满后最多容忍多久去补齐。
     *
     * 跨夜充电常见"最后一次采样在 23:44、第二天 12:17 才再打开 App"的情形（Doze 期间没有采样），
     * 窗口取 24 小时才能覆盖；再长就有把两次充电并成一次的风险。
     */
    private const val COMPLETION_WINDOW_MS = 24 * 60 * 60_000L

    private const val MIN_GAIN_SOC = 0.5

    fun build(samples: List<SampleView>): List<ChargeSession> {
        val ordered = samples.sortedBy { it.atMs }
        val vin = ordered.firstOrNull()?.vin ?: ""
        val result = mutableListOf<ChargeSession>()
        var startMs = 0L
        var startSoc = 0.0
        var lastSoc = 0.0
        var lastMs = 0L
        var open = false

        fun flush(endMs: Long, endSoc: Double) {
            if (!open) return
            open = false
            val gain = endSoc - startSoc
            if (gain < MIN_GAIN_SOC) return
            val endedAt = maxOf(endMs, lastMs)
            result += ChargeSession(
                vin = vin,
                startMs = startMs,
                endMs = endedAt,
                startSoc = startSoc,
                endSoc = endSoc,
                // 结束时间比最后一条充电样本晚了半小时以上，说明中途没有任何采样
                endSampledLate = endedAt - lastMs > 30 * 60_000L,
            )
        }

        ordered.forEach { sample ->
            if (sample.charging) {
                if (open && sample.soc < lastSoc - SOC_TOLERANCE) {
                    // SOC 掉下来了：上一次充电确实结束了
                    flush(lastMs, lastSoc)
                }
                if (!open) {
                    open = true
                    startMs = sample.atMs
                    startSoc = sample.soc
                }
                lastSoc = sample.soc
                lastMs = sample.atMs
            } else if (open) {
                val completedWhileAway = sample.soc >= lastSoc + SOC_TOLERANCE &&
                    sample.atMs - lastMs <= COMPLETION_WINDOW_MS
                if (completedWhileAway) {
                    flush(sample.atMs, sample.soc)
                } else {
                    flush(lastMs, lastSoc)
                }
            }
        }
        flush(lastMs, lastSoc)
        return result.sortedByDescending { it.startMs }
    }
}
