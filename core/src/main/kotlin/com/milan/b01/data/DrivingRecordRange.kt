package com.milan.b01.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** 毫秒时间戳区间（近 7 天里程接口用毫秒）。 */
data class MillisecondRange(val beginMs: Long, val endMs: Long)

/** 秒时间戳区间（里程明细、上周构成接口用秒）。 */
data class SecondRange(val beginSeconds: Long, val endSeconds: Long)

/**
 * 能耗接口的时间窗口。
 *
 * 车端统计按"自然日/自然周"切分，不能拿 `now - 7 天` 直接顶替：
 * - 近 7 天里程是"今天 0 点往前 6 天的 0 点 → 现在"，含今天共 7 个自然日，官方 App 的折线才有 7 个完整日；
 * - 上周构成是"上周一 0 点 → 上周日 23:59:59"，传最近 7 天会混进本周数据。
 *
 * 时区固定用车辆运营时区（Asia/Shanghai），不跟随手机时区，否则跨时区出行会错位一天。
 */
object DrivingRecordRange {

    val siteZone: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 近 7 天：含今天在内共 7 个自然日，起点是 6 天前的 0 点（毫秒）。 */
    fun recentMileage(nowMs: Long, zone: ZoneId = siteZone): MillisecondRange {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val begin = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        return MillisecondRange(begin, nowMs)
    }

    /** 上周：上周一 0 点 → 上周日 23:59:59（秒）。 */
    fun previousWeek(nowMs: Long, zone: ZoneId = siteZone): SecondRange {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val lastMonday = thisMonday.minusWeeks(1)
        val begin = lastMonday.atStartOfDay(zone).toInstant().epochSecond
        val end = thisMonday.atStartOfDay(zone).toInstant().epochSecond - 1
        return SecondRange(begin, end)
    }
}
