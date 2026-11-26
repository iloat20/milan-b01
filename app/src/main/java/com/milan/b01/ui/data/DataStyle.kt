package com.milan.b01.ui.data

import androidx.compose.ui.graphics.Color
import com.milan.b01.data.DrivingRecordRange
import com.milan.b01.data.EnergyPoint
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanChartSlice1
import com.milan.b01.ui.theme.MilanChartSlice2
import com.milan.b01.ui.theme.MilanChartSlice3

/**
 * 数据页共用的配色、格式化器与时间文案。
 *
 * 从 `DataScreen.kt` 抽出：这些符号被概览、充电、趋势三个分节文件共用，
 * 放在同一个文件里，改配色/格式只需改一处，也避免各分节各写一份 `SimpleDateFormat`。
 */

internal val Accent = MilanText
internal val Muted = MilanSecondary
internal val Faint = MilanTertiary

/**
 * 格式化器复用。
 *
 * 这两处（充电记录与原始采样时间）在重组路径上按行调用：每次 new 一个 SimpleDateFormat
 * 都要重新解析模式串并分配内部 Calendar，几十行一屏就会产生几十个临时对象。
 * 只在 Compose 主线程使用，不存在 SimpleDateFormat 的线程安全问题。
 */
internal val DAY_FORMAT = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
internal val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.US)
internal val SliceColors = listOf(
    MilanText,
    MilanChartSlice1,
    MilanChartSlice2,
    MilanChartSlice3,
)

/** 服务端 `day`（ISO 日期）→ 今天 / 昨天 / M/D。图表轴用短格式，避免 7 个标签挤在一起。 */
internal fun dayLabel(label: String, nowMs: Long): String {
    val date = parseIsoDate(label) ?: return label
    // 服务端按车辆运营时区（Asia/Shanghai）切日；跟随手机时区会让跨时区出行错一天。
    val today = Instant.ofEpochMilli(nowMs).atZone(DrivingRecordRange.siteZone).toLocalDate()
    return when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> "${date.monthValue}/${date.dayOfMonth}"
    }
}

/** 摘要行用的完整日期：今天 / 昨天 / M月D日；和图轴共享同一套日界。 */
internal fun dayLabelLong(label: String, nowMs: Long): String {
    val date = parseIsoDate(label) ?: return label
    val today = Instant.ofEpochMilli(nowMs).atZone(DrivingRecordRange.siteZone).toLocalDate()
    return when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> "${date.monthValue}月${date.dayOfMonth}日"
    }
}

/** 周区间 → 本周 / 上周 / 起始 M/D。 */
internal fun weekLabel(point: EnergyPoint, nowMs: Long): String {
    val start = parseIsoDate(point.label) ?: return point.label
    val end = point.endLabel?.let(::parseIsoDate) ?: start.plusDays(6)
    val today = Instant.ofEpochMilli(nowMs).atZone(DrivingRecordRange.siteZone).toLocalDate()
    val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val lastWeekEnd = thisMonday.minusDays(1)
    return when {
        !today.isBefore(start) && !today.isAfter(end) -> "本周"
        end == lastWeekEnd -> "上周"
        else -> "${start.monthValue}/${start.dayOfMonth}"
    }
}

internal fun parseIsoDate(text: String): LocalDate? =
    runCatching { LocalDate.parse(text.substringBefore('T').substringBefore(' ').trim()) }.getOrNull()

internal fun relativeTime(atMs: Long, nowMs: Long): String {
    val diff = (nowMs - atMs).coerceAtLeast(0L)
    val minutes = diff / 60_000L
    return when {
        minutes < 60 -> "${minutes.coerceAtLeast(1)} 分钟前"
        minutes < 24 * 60 -> "${minutes / 60} 小时前"
        else -> "${minutes / (24 * 60)} 天前"
    }
}

internal fun dayText(ms: Long): String = DAY_FORMAT.format(Date(ms))

internal fun durationText(ms: Long): String {
    val minutes = (ms / 60_000L).toInt()
    if (minutes < 60) return "${minutes} 分钟"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) "${hours} 小时" else "${hours} 小时 ${rest} 分"
}

internal fun formatNumber(value: Double, digits: Int? = null): String {
    if (!value.isFinite()) return "—"
    if (digits != null) return String.format(Locale.US, "%.${digits}f", value)
    return if (value >= 100 || value == value.toLong().toDouble()) {
        // 6105 km / 1240 kWh 在手机上连在一起读很费劲；千位分隔只影响默认格式，
        // 速度、百分比等显式 digits 的调用保持原样。
        String.format(Locale.US, "%,.0f", value)
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

internal fun formatKm(value: Double?): String =
    if (value == null || !value.isFinite()) "—" else "${formatNumber(value)} km"

internal fun timeText(ms: Long): String =
    if (ms <= 0) "—" else TIME_FORMAT.format(Date(ms))
