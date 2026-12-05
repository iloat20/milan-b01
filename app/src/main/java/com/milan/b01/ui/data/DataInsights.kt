package com.milan.b01.ui.data

import com.milan.b01.data.DrivingRecordRange
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import java.time.Instant

/**
 * 首页数据卡的“口径层”：只判断车端近 7 天里程是否真的覆盖最近 7 个自然日，
 * 不补缺失点、不跨口径。周趋势图与环比结论已随全屏数据页删除。
 */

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
    if (isRecentSevenDayMileage(report, nowMs)) "近 7 天里程" else "最近记录里程"
