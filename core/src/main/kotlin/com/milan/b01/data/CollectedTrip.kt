package com.milan.b01.data

import kotlin.math.abs
import kotlin.math.max

/**
 * 一条行程采样点。
 *
 * 小零助手 0.9.0 的做法不是读某个隐藏的云端逐段接口，而是**在后台按间隔采样车况**：
 * 采样点里同时带车速、电池电压/电流、SOC、续航、总里程与经纬度，行程结束后再用这些
 * 事实重建里程、电量、最高车速和起终点。MILAN 这里只保留同样的“事实字段”，
 * 任何一项没采到就留 null，界面显示“—”，不用 SOC×容量之类的公式反推。
 *
 * 电压/电流用于对时间积分得到净放电量：`Σ((V1+V2)/2 * (I1+I2)/2 * Δt)`。
 * 电流方向按“净放电”取绝对值；能量回收会自然抵扣，不另做估算。
 */
data class TripSamplePoint(
    val atMs: Long,
    val speedKmh: Double? = null,
    val soc: Double? = null,
    val rangeKm: Double? = null,
    val odometerKm: Double? = null,
    val packVoltageV: Double? = null,
    val packCurrentA: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val charging: Boolean = false,
    val gear: String? = null,
)

/**
 * 由本机采样重建出的一段行程。
 *
 * 与 [ServerTrip] 分开：后者是零跑云端返回的记录，字段由服务端决定；本类型只声明
 * “采样能证明什么”。[energyKwh] 为 null 表示电压/电流覆盖不足，不能积分；
 * [maxSpeedKmh] 为 null 表示采样里没有车速；地址未解析时为 null。
 */
data class CollectedTrip(
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    val durationMs: Long,
    val drivingDurationMs: Long = durationMs,
    val energyKwh: Double? = null,
    val maxSpeedKmh: Double? = null,
    val startSoc: Double? = null,
    val endSoc: Double? = null,
    val startRangeKm: Double? = null,
    val endRangeKm: Double? = null,
    val startLatitude: Double? = null,
    val startLongitude: Double? = null,
    val endLatitude: Double? = null,
    val endLongitude: Double? = null,
    val startAddress: String? = null,
    val endAddress: String? = null,
    val sampleCount: Int = 0,
) {
    val socDrop: Double?
        get() = if (startSoc != null && endSoc != null) {
            (startSoc - endSoc).coerceAtLeast(0.0)
        } else {
            null
        }

    val rangeDropKm: Double?
        get() = if (startRangeKm != null && endRangeKm != null) {
            (startRangeKm - endRangeKm).coerceAtLeast(0.0)
        } else {
            null
        }

    /** 只有电量和里程都成立时才给百公里电耗；不做“按容量估算”。 */
    val efficiencyKwhPer100Km: Double?
        get() = energyKwh?.takeIf { distanceKm > 0.0 }?.let { it / distanceKm * 100.0 }
}

/**
 * 采样点 → 行程。
 *
 * 切段规则对齐“小零助手”可观察行为：有车速（或档位在 D/R 且没有车速）视为行驶；
 * 连续停车 [STOP_END_MS] 结束一段；采样间断超过 [MAX_GAP_MS] 不再把两段拼起来；
 * 总里程差不足 [MIN_TRIP_KM] 的短途丢弃（官方也会过滤）。
 *
 * 纯函数，不依赖 Android；所有阈值都是常量，单测直接覆盖。
 */
object TripSampleBuilder {

    /** 与官方/小零助手一致的短途过滤阈值。 */
    const val MIN_TRIP_KM = 1.0

    /** 停车多久算一段结束。 */
    const val STOP_END_MS = 10 * 60_000L

    /** 采样断档超过这个时间，不能把两段当成一段。 */
    const val MAX_GAP_MS = 30 * 60_000L

    /** 相邻采样间隔超过这个时间，不参与电量积分（避免把停车几小时算进去）。 */
    const val MAX_INTEGRATION_GAP_MS = 3 * 60_000L

    /** 电压/电流有效覆盖时长占比低于这个值，电量留空；宁可“—”，也不把缺样的积分当全程。 */
    const val MIN_ENERGY_COVERAGE = 0.9

    private const val MIN_MOVING_SPEED = 0.5

    fun build(
        samples: List<TripSamplePoint>,
        nowMs: Long = Long.MAX_VALUE,
    ): List<CollectedTrip> {
        val sorted = samples
            .filter { it.atMs > 0 }
            .sortedBy { it.atMs }
        if (sorted.size < 2) return emptyList()

        val result = mutableListOf<CollectedTrip>()
        var current = mutableListOf<TripSamplePoint>()
        var lastMovingAtMs = 0L

        fun flush() {
            if (current.size >= 2) {
                buildOne(current, lastMovingAtMs)?.let(result::add)
            }
            current = mutableListOf()
            lastMovingAtMs = 0L
        }

        for (sample in sorted) {
            if (current.isEmpty()) {
                if (isMoving(sample)) {
                    current.add(sample)
                    lastMovingAtMs = sample.atMs
                }
                continue
            }

            val previous = current.last()
            if (sample.atMs - previous.atMs > MAX_GAP_MS) {
                flush()
                if (isMoving(sample)) {
                    current.add(sample)
                    lastMovingAtMs = sample.atMs
                }
                continue
            }

            current.add(sample)
            if (isMoving(sample)) {
                lastMovingAtMs = sample.atMs
            } else if (lastMovingAtMs > 0L && sample.atMs - lastMovingAtMs >= STOP_END_MS) {
                flush()
            }
        }

        // 还在行驶（或刚停车不到 10 分钟）的那一段不展示：官方也是“行程结束后才生成”。
        // 外部传入 nowMs 时，最后一段必须已经停够 STOP_END_MS 才 flush。
        val stillOpen = lastMovingAtMs > 0L &&
            nowMs != Long.MAX_VALUE &&
            nowMs - lastMovingAtMs < STOP_END_MS
        if (!stillOpen) flush()

        return result.sortedByDescending { it.startMs }
    }

    private fun buildOne(
        samples: List<TripSamplePoint>,
        lastMovingAtMs: Long,
    ): CollectedTrip? {
        if (lastMovingAtMs <= samples.first().atMs) return null
        val endAt = samples.lastOrNull { it.atMs <= lastMovingAtMs }?.atMs ?: return null
        // 只统计“最后一次移动”之前的采样：停车等 10 分钟确认结束期间的寄生电流
        // 不属于这段行程，算进去会把 2 km 的耗电虚增零点几度。
        val movement = samples.filter { it.atMs <= endAt }

        // 里程优先用总里程差：官方车况的 totalMileage 是 0.1 km 分辨率，
        // 2 km 的行程能稳定得到 2.0；GPS 轨迹只用于地址，不用来折算里程。
        val firstOdo = movement.firstOrNull { it.odometerKm != null }?.odometerKm ?: return null
        val lastOdo = movement.lastOrNull { it.odometerKm != null }?.odometerKm ?: return null
        val distance = lastOdo - firstOdo
        if (distance < MIN_TRIP_KM) return null

        val start = movement.first()
        val end = movement.last()

        val maxSpeed = movement.mapNotNull { it.speedKmh }.maxOrNull()
        val drivingDuration = drivingDurationMs(movement)
        val energy = integrateEnergyKwh(movement)

        return CollectedTrip(
            startMs = start.atMs,
            endMs = endAt,
            distanceKm = distance,
            durationMs = (endAt - start.atMs).coerceAtLeast(0L),
            drivingDurationMs = drivingDuration,
            energyKwh = energy,
            maxSpeedKmh = maxSpeed,
            startSoc = firstValue(movement) { it.soc },
            endSoc = lastValue(movement) { it.soc },
            startRangeKm = firstValue(movement) { it.rangeKm },
            endRangeKm = lastValue(movement) { it.rangeKm },
            startLatitude = firstValue(movement) { it.latitude },
            startLongitude = firstValue(movement) { it.longitude },
            endLatitude = lastValue(movement) { it.latitude },
            endLongitude = lastValue(movement) { it.longitude },
            sampleCount = movement.size,
        )
    }

    private fun drivingDurationMs(samples: List<TripSamplePoint>): Long {
        var total = 0L
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = b.atMs - a.atMs
            if (dt <= 0L || dt > MAX_INTEGRATION_GAP_MS) continue
            if (isMoving(a) || isMoving(b)) total += dt
        }
        return total
    }

    /**
     * 电压×电流对时间积分。
     *
     * 只有相邻两点都带电压/电流、且间隔不超过 [MAX_INTEGRATION_GAP_MS] 才计入；
     * 有效覆盖不足 [MIN_ENERGY_COVERAGE] 时返回 null。净积分取绝对值：
     * 电流符号在不同车型上不一致，绝对值只消除符号，不改变“净放电/回充抵扣”的语义。
     */
    private fun integrateEnergyKwh(samples: List<TripSamplePoint>): Double? {
        var coveredMs = 0L
        var totalMs = 0L
        var wattMilliseconds = 0.0
        var hasUnknownGap = false
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val dt = b.atMs - a.atMs
            if (dt <= 0L) continue
            if (dt > MAX_INTEGRATION_GAP_MS) {
                // 3 分钟以上没有采样：中间耗了多少电没人知道，不能只把两端积分相加。
                hasUnknownGap = true
                continue
            }
            totalMs += dt
            if (a.charging || b.charging) continue
            val v1 = a.packVoltageV ?: continue
            val v2 = b.packVoltageV ?: continue
            val i1 = a.packCurrentA ?: continue
            val i2 = b.packCurrentA ?: continue
            if (!v1.isFinite() || !v2.isFinite() || !i1.isFinite() || !i2.isFinite()) continue
            val power = ((v1 + v2) / 2.0) * ((i1 + i2) / 2.0)
            wattMilliseconds += power * dt
            coveredMs += dt
        }
        if (hasUnknownGap) return null
        if (totalMs <= 0L) return null
        val coverage = coveredMs.toDouble() / totalMs.toDouble()
        if (coverage < MIN_ENERGY_COVERAGE) return null
        // W·ms → kWh：1 kWh = 3_600_000 W·s = 3_600_000_000 W·ms。
        val kwh = abs(wattMilliseconds) / 3_600_000_000.0
        return if (kwh.isFinite()) kwh else null
    }

    private fun isMoving(sample: TripSamplePoint): Boolean {
        val speed = sample.speedKmh
        if (speed != null) return speed > MIN_MOVING_SPEED
        return when (sample.gear?.trim()?.uppercase()) {
            "D", "R", "S", "M" -> true
            else -> false
        }
    }

    private fun <T> firstValue(samples: List<TripSamplePoint>, selector: (TripSamplePoint) -> T?): T? =
        samples.firstNotNullOfOrNull(selector)

    private fun <T> lastValue(samples: List<TripSamplePoint>, selector: (TripSamplePoint) -> T?): T? =
        samples.asReversed().firstNotNullOfOrNull(selector)

    /** 保留给 UI/统计的最小工具：确认差值为正。 */
    fun positiveDelta(from: Double?, to: Double?): Double? =
        if (from != null && to != null) max(0.0, from - to) else null
}
