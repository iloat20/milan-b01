package com.milan.b01.ui.data

import com.milan.b01.data.ServerTrip

/**
 * 云端逐段行程的驾驶摘要。
 *
 * 只使用服务端已返回的 `totalMileage`、`routeStartTs/routeEndTs` 与 `maxSpeed`：
 * - 平均车速 = 总里程 ÷ 总时长（含停车等待，不是行驶均速）；
 * - 最高车速 = 各段 `maxSpeed` 的最大值；
 * - 最近一段同时保留里程与时长，页面上可以直接读成“多远、开了多久”。
 *
 * 急加速、急刹、怠速需要连续车速/档位采样，云端逐段记录没有这些字段，
 * 这里不按最高车速或时长反推。
 */
internal data class DrivingSummary(
    val tripCount: Int,
    val totalDistanceKm: Double,
    val averageSpeedKmh: Double?,
    val maxSpeedKmh: Double?,
    val latestTripAtMs: Long?,
    val latestDistanceKm: Double?,
    val latestDurationMs: Long,
)

internal fun summarizeDriving(
    trips: List<ServerTrip>,
    maxTrips: Int = 30,
): DrivingSummary? {
    if (maxTrips <= 0) return null
    val usable = trips
        .asSequence()
        .filter { it.distanceKm > 0.0 && it.durationMs > 0L }
        .sortedByDescending { it.startMs }
        .take(maxTrips)
        .toList()
    if (usable.isEmpty()) return null

    val totalDistance = usable.sumOf { it.distanceKm }
    val totalDurationMs = usable.fold(0L) { total, trip -> total + trip.durationMs }
    val averageSpeed = totalDistance
        .div(totalDurationMs / 3_600_000.0)
        .takeIf { it.isFinite() && it > 0.0 && it <= 250.0 }
    val maxSpeed = usable
        .mapNotNull { trip -> trip.maxSpeedKmh?.takeIf { it > 0.0 && it <= 300.0 } }
        .maxOrNull()

    val latest = usable.first()
    return DrivingSummary(
        tripCount = usable.size,
        totalDistanceKm = totalDistance,
        averageSpeedKmh = averageSpeed,
        maxSpeedKmh = maxSpeed,
        latestTripAtMs = latest.startMs,
        latestDistanceKm = latest.distanceKm,
        latestDurationMs = latest.durationMs,
    )
}
