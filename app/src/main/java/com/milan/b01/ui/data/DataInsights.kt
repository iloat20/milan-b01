package com.milan.b01.ui.data

import com.milan.b01.data.DrivingRecordRange
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import java.time.Instant

/**
 * 数据页的“结论层”：只把已经拿到的服务端点值做最小算术，不补缺失点、不跨口径。
 *
 * 页面此前把六个周点画成柱状图就结束，用户要自己数柱子才知道“这周比上周高还是低”。
 * 这里把最新周、上一周和窗口均值算成可直接阅读的结论；输入全部来自 `weeklyEC[]`，
 * 任一值非法就整组不展示，避免拿半组数据下结论。
 */
internal data class WeeklyInsight(
    val current: EnergyPoint,
    val previous: EnergyPoint?,
    val average: Double,
) {
    val delta: Double?
        get() = previous?.let { current.value - it.value }

    /** 只在上一周有正数时才给百分比，避免 0 做除数。 */
    val deltaPercent: Double?
        get() = previous
            ?.takeIf { it.value > 0.0 }
            ?.let { (current.value - it.value) / it.value * 100.0 }
}

internal fun weeklyInsight(points: List<EnergyPoint>): WeeklyInsight? {
    if (points.isEmpty() || points.any { !it.value.isFinite() }) return null
    return WeeklyInsight(
        current = points.last(),
        previous = points.getOrNull(points.lastIndex - 1),
        average = points.map { it.value }.average(),
    )
}

/**
 * 车端“近 7 天里程”是否真的覆盖最近 7 个自然日。
 *
 * 里程接口失败时会退到“提车至今”回退，解析器只取最近 7 行；这 7 行可能横跨几个月。
 * 此时页面不能再写“近 7 天”，否则数字本身没错、标签却在误导。
 */
internal fun isRecentSevenDayMileage(report: EnergyReport, nowMs: Long): Boolean {
    val points = report.mileageTrend
    if (points.isEmpty()) return false
    // 服务端按车辆运营时区切日；手机时区跨区时不能把日期算早/算晚一天。
    val today = Instant.ofEpochMilli(nowMs).atZone(DrivingRecordRange.siteZone).toLocalDate()
    val earliest = today.minusDays(6)
    return points.all { point ->
        val date = parseIsoDate(point.label) ?: return@all false
        !date.isBefore(earliest) && !date.isAfter(today)
    }
}

internal fun mileageWindowTitle(report: EnergyReport, nowMs: Long): String =
    if (isRecentSevenDayMileage(report, nowMs)) "近 7 天里程" else "最近记录里程"

internal fun mileageWindowHeroLabel(report: EnergyReport, nowMs: Long): String =
    if (isRecentSevenDayMileage(report, nowMs)) "近 7 天行驶" else "最近记录行驶"

/**
 * 每日里程的派生摘要：只对已经拿到的 [EnergyPoint] 求和、取最大、数有行驶的天数，
 * 不按 7 天外推，也不把缺失日期补零。
 *
 * `recentWindow` 决定文案能否说“7 天”：接口回退到“提车至今”时，这 7 行可能横跨几个月，
 * 此时分母叫“记录日”，日均也只能叫“记录日日均”。
 */
internal data class MileageSummary(
    val averageKm: Double,
    val best: EnergyPoint,
    val activeDays: Int,
    val windowDays: Int,
    val recentWindow: Boolean,
)

internal fun mileageSummary(
    points: List<EnergyPoint>,
    recentWindow: Boolean,
): MileageSummary? {
    if (points.isEmpty() || points.any { !it.value.isFinite() }) return null
    val best = points.maxByOrNull { it.value } ?: return null
    val total = points.sumOf { it.value.coerceAtLeast(0.0) }
    return MileageSummary(
        averageKm = total / points.size,
        best = best,
        activeDays = points.count { it.value > 0.0 },
        windowDays = points.size,
        recentWindow = recentWindow,
    )
}
