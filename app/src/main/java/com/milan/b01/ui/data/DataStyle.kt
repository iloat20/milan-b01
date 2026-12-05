package com.milan.b01.ui.data

import androidx.compose.ui.graphics.Color
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import java.time.LocalDate
import java.util.Locale

/**
 * 首页数据卡共用的配色与格式化器。
 *
 * 全屏数据页删除后，这里只保留 [OverviewHero] 和首页摘要仍在用的符号；
 * 充电记录时间格式、切片颜色、周标签已随数据页一起删掉。
 */

internal val Accent = MilanText
internal val Muted = MilanSecondary
internal val Faint = MilanTertiary

internal fun parseIsoDate(text: String): LocalDate? =
    runCatching { LocalDate.parse(text.substringBefore('T').substringBefore(' ').trim()) }.getOrNull()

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
