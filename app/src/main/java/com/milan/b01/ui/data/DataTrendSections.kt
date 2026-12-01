package com.milan.b01.ui.data

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanWarning
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanChartBar
import com.milan.b01.ui.theme.MilanTextSize

/**
 * 趋势与构成：里程、周能耗、自上次充电、远程操作记录、柱状图与构成条。
 *
 * 图表只依赖 [EnergyPoint]，与具体接口字段解耦；改版式不会碰到概览的累计口径。
 */

/**
 * 近 7 天里程：车端 `detail[]` 的每日里程。
 *
 * 日期转成"今天/昨天/M/D"再画，服务端回的是 ISO `day`，直接用会显示成 "2026-11-16"。
 */
@Composable
internal fun MileageSection(report: EnergyReport, nowMs: Long) {
    val points = remember(report.mileageTrend, nowMs) {
        report.mileageTrend.map { it.copy(label = dayLabel(it.label, nowMs)) }
    }
    val recentWindow = remember(report.mileageTrend, nowMs) {
        isRecentSevenDayMileage(report, nowMs)
    }
    Spacer(Modifier.height(14.dp))
    SectionCard(
        title = mileageWindowTitle(report, nowMs),
        subtitle = report.recentMileageKm?.let {
            if (recentWindow) {
                "合计 ${formatKm(it)}"
            } else {
                "合计 ${formatKm(it)} · 最近 ${points.size} 个有数据日"
            }
        } ?: "车端统计",
    ) {
        // 当天一行：车端 `detail[]` 里 `day == 今天` 的那行 + 今日能耗（逐日能耗字段）。
        // 当天还没结束时这两个数只代表"截至这次刷新"，所以标签就叫"今天"，不加"全天"。
        val todayKm = report.todayMileageKm
        val todayEnergy = report.todayEnergyKwh
        if (todayKm != null || todayEnergy != null) {
            Row(modifier = Modifier.fillMaxWidth()) {
                HeroStat(
                    label = "今天",
                    value = todayKm?.let { "${formatNumber(it)} km" } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                HeroStat(
                    label = "今日能耗",
                    value = todayEnergy?.let { "${formatNumber(it)} kWh" } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                val todayAverage = if (todayKm != null && todayEnergy != null && todayKm > 0.0) {
                    todayEnergy / todayKm * 100.0
                } else {
                    null
                }
                if (todayAverage != null) {
                    HeroStat(
                        label = "今日电耗",
                        value = "${formatNumber(todayAverage)} kWh/100km",
                        modifier = Modifier.weight(1.4f),
                    )
                }
            }
            if (todayEnergy == null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "今日能耗暂无：车端没有逐日能耗字段。",
                    style = MaterialTheme.typography.labelSmall,
                    color = Faint,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        if (points.isNotEmpty()) {
            TrendChart(points, unit = "km", showPeak = false)
            mileageSummary(points, recentWindow)?.let { summary ->
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    HeroStat(
                        label = if (summary.recentWindow) "日均" else "记录日均",
                        value = "${formatNumber(summary.averageKm)} km",
                        modifier = Modifier.weight(1f),
                    )
                    HeroStat(
                        label = "最高 · ${dayLabelLong(summary.best.label, nowMs)}",
                        value = "${formatNumber(summary.best.value)} km",
                        modifier = Modifier.weight(1f),
                    )
                    HeroStat(
                        label = "有行驶",
                        value = "${summary.activeDays}/${summary.windowDays} 天",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Text(
                "车端还没有返回每日里程。",
                style = MaterialTheme.typography.bodySmall,
                color = Faint,
            )
        }
    }
}

/**
 * 周能耗趋势：`weeklyEC[]` 的每周百公里电耗。
 *
 * 最后一根柱子是最近一周；标签优先用"本周/上周"，其余用周起始日期。
 */
@Composable
internal fun WeeklyTrendSection(report: EnergyReport, nowMs: Long) {
    val points = remember(report.weeklyTrend, nowMs) {
        report.weeklyTrend.map { it.copy(label = weekLabel(it, nowMs)) }
    }
    val insight = remember(points) { weeklyInsight(points) }
    Spacer(Modifier.height(14.dp))
    SectionCard(
        title = "能耗趋势",
        // 副标题直接给单位：下面的“本周 11.4 · 上周 12.1 · 均值 11.9”不再是无单位数字。
        subtitle = if (points.isEmpty()) null else "近 ${points.size} 周 · kWh/100km",
    ) {
        if (points.isNotEmpty()) {
            TrendChart(points, unit = "kWh/100km", peakLabel = "最高")
            insight?.let { InsightSummary(it, points.size) }
        } else {
            Text(
                "车端还没有足够的周行驶记录，满一周并同步后会出现在这里。",
                style = MaterialTheme.typography.bodySmall,
                color = Faint,
            )
        }
    }
}

/**
 * 柱状图只给形状，这里给结论：最新一周、上一周和窗口均值。
 *
 * 三个值都由服务端 `weeklyEC[]` 直接算出；当前周若还没过完，仍按服务端返回的点值展示，
 * 不自行补日、不把未完整周外推成整周。
 */
@Composable
private fun InsightSummary(insight: WeeklyInsight, pointCount: Int) {
    Spacer(Modifier.height(10.dp))
    Text(
        buildString {
            append("${insight.current.label} ${formatNumber(insight.current.value)}")
            insight.previous?.let {
                append(" · ${it.label} ${formatNumber(it.value)}")
            }
            append(" · 近 $pointCount 周均值 ${formatNumber(insight.average)}")
        },
        style = MaterialTheme.typography.labelSmall,
        color = Muted,
    )
    val previous = insight.previous ?: return
    val delta = insight.delta ?: return
    val deltaText = when {
        delta == 0.0 -> "与${previous.label}持平"
        else -> {
            val sign = if (delta > 0.0) "+" else "−"
            val percent = insight.deltaPercent?.let {
                "（${if (it > 0.0) "+" else "−"}${formatNumber(kotlin.math.abs(it), 0)}%）"
            }.orEmpty()
            "较${previous.label} $sign${formatNumber(kotlin.math.abs(delta))}$percent"
        }
    }
    Spacer(Modifier.height(4.dp))
    Text(
        deltaText,
        style = MaterialTheme.typography.labelSmall,
        color = when {
            delta < 0.0 -> MilanSuccess
            delta > 0.0 -> MilanWarning
            else -> Faint
        },
    )
}

@Composable
internal fun ColumnScope.TrendChart(
    points: List<EnergyPoint>,
    unit: String,
    peakLabel: String = "最高",
    showPeak: Boolean = true,
) {
    val peak = remember(points) { points.maxOfOrNull { it.value }?.coerceAtLeast(0.0) ?: 0.0 }
    // 只有一个 4 km 的日子时，按 4 撑满会让柱子变成一根巨胶囊；给个下限让比例可读。
    val scale = remember(peak) { maxOf(peak * 1.25, 5.0) }
    val average = remember(points) {
        points.map { it.value }.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() }
    }
    val barColor = MilanChartBar
    // 每个柱子先给数字：只看高度无法知道“今天到底是 9 km 还是 10 km”。
    // 7 天/6 周窗口每格至少 45dp，10sp 的数字放得下；与下方 Canvas 使用同样的
    // 等宽槽位，数字和柱子中心一一对齐。
    Row(modifier = Modifier.fillMaxWidth()) {
        points.forEachIndexed { index, point ->
            Text(
                formatNumber(point.value),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = if (index == points.lastIndex) MilanText else Muted,
                fontSize = MilanTextSize.Chart,
                maxLines = 1,
                softWrap = false,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
    Spacer(Modifier.height(3.dp))
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(128.dp),
    ) {
        val count = points.size.coerceAtLeast(1)
        val slot = size.width / count
        val barWidth = (slot * 0.42f).coerceIn(6f, 26.dp.toPx())
        val corner = 6.dp.toPx()
        val baseline = size.height - 2f
        val chartHeight = size.height - 14f
        // 均值参考线：柱图只给形状，这条虚线让“高于/低于平时”不用自己心算。
        average?.let { avg ->
            if (avg > 0.0) {
                val y = (baseline - (avg / scale).toFloat() * chartHeight)
                    .coerceIn(0f, baseline)
                drawLine(
                    color = MilanText.copy(alpha = 0.20f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(5.dp.toPx(), 5.dp.toPx()),
                    ),
                )
            }
        }
        points.forEachIndexed { index, point ->
            val ratio = (point.value / scale).toFloat().coerceIn(0.03f, 1f)
            val barHeight = ratio * chartHeight
            val left = slot * index + (slot - barWidth) / 2f
            drawRoundRect(
                color = if (index == points.lastIndex) Accent else barColor,
                topLeft = Offset(left, baseline - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(corner, corner),
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    // 30 天窗口时每个点都画标签会把 "11/1" 和 "11/10" 叠在一起（见 trendLabelIndices）。
    // 空位仍然占 weight，柱子的横向位置才和上面的 Canvas 对齐。
    val labelIndices = remember(points.size) { trendLabelIndices(points.size).toSet() }
    Row(modifier = Modifier.fillMaxWidth()) {
        points.forEachIndexed { index, point ->
            Text(
                if (index in labelIndices) point.label else "",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
                fontSize = MilanTextSize.Chart,
                maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    if (showPeak) {
        Text(
            "$peakLabel ${formatNumber(peak)} $unit",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )
    }
}
