package com.milan.b01.data

/** 一次完整充电会话（由连续 charging 采样点重建）。 */
data class ChargeSession(
    val vin: String,
    val startMs: Long,
    val endMs: Long,
    val startSoc: Double,
    val endSoc: Double,
    val energyKwh: Double,
) {
    val gainSoc: Double get() = endSoc - startSoc
    val durationMs: Long get() = endMs - startMs
}

object ChargeSessionBuilder {

    /** 采样间隔超过这个值就认为充电中断（后台 15min 刷新 ×2 的余量）。 */
    private const val GAP_MS = 30 * 60_000L
    private const val MIN_GAIN_SOC = 0.5

    fun build(samples: List<StatusSample>, batteryKwh: Double): List<ChargeSession> {
        val ordered = samples.sortedBy { it.atMs }
        val vin = ordered.firstOrNull()?.vin ?: ""
        val result = mutableListOf<ChargeSession>()
        var startMs = 0L
        var startSoc = 0.0
        var lastSoc = 0.0
        var lastMs = 0L
        var open = false

        fun flush() {
            if (!open) return
            val gain = lastSoc - startSoc
            if (gain >= MIN_GAIN_SOC) {
                result += ChargeSession(
                    vin = vin,
                    startMs = startMs,
                    endMs = lastMs,
                    startSoc = startSoc,
                    endSoc = lastSoc,
                    energyKwh = batteryKwh * gain / 100.0,
                )
            }
            open = false
        }

        ordered.forEach { sample ->
            if (sample.charging) {
                if (open && sample.atMs - lastMs > GAP_MS) flush()
                if (!open) {
                    open = true
                    startMs = sample.atMs
                    startSoc = sample.soc
                }
                lastSoc = sample.soc
                lastMs = sample.atMs
            } else if (open) {
                if (sample.atMs - lastMs > GAP_MS) {
                    flush()
                } else {
                    lastMs = sample.atMs
                    flush()
                }
            }
        }
        flush()
        return result.sortedByDescending { it.startMs }
    }
}
