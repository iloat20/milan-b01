package com.milan.b01.ui.data

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.MileageAlignment
import com.milan.b01.data.MileageCaliber
import com.milan.b01.data.MileageComparison
import com.milan.b01.data.MileageConsistencyCopy
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanWarning
import kotlin.math.abs

/**
 * 概览段：主数字、累计口径、里程一致性、原始字段，以及通用卡片骨架。
 *
 * 与充电/趋势分开后，改概览版式不会碰到列表行与图表。
 */

/**
 * 概览顶部主数字。空态/错误态与报表主体分开，避免整页重建时把长列表也组合一遍。
 */
@Composable
internal fun OverviewHero(state: DataUiState, onRetry: () -> Unit) {
    val report = state.report
    when {
        report != null && !report.isEmpty -> EnergyHero(report, state.nowMs)
        state.isLoading -> LoadingBlock()
        state.error != null -> ErrorBlock(state.error.orEmpty(), onRetry)
        else -> EmptyBlock()
    }
}

/**
 * 能耗主卡：综合能耗优先用车端 `rankResult.hundredKmEC`；
 * 车端只给了累计能耗与总里程时才按 "累计 ÷ 里程" 推算，并在标题里写明口径。
 */
@Composable
internal fun EnergyHero(report: EnergyReport, nowMs: Long) {
    val caption = when {
        report.averageConsumption != null -> "综合能耗 · 车端"
        report.derivedAverageConsumption != null -> "综合能耗 · 累计能耗÷总里程"
        else -> "综合能耗"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(MilanSurface)
            .padding(22.dp),
    ) {
        Text(caption, style = MaterialTheme.typography.labelMedium, color = Muted)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                report.derivedAverageConsumption?.let { formatNumber(it) } ?: "—",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = Color.White,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                "kWh/100km",
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                // 接口回退到“提车至今”时，最近 7 行可能不是最近 7 个自然日；
                // 标签跟着真实窗口切换，不能让数字对、时间口径错。
                label = mileageWindowHeroLabel(report, nowMs),
                value = formatKm(report.recentMileageKm),
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "累计能耗 · 车端",
                value = report.cumulativeEnergyKwh?.let { "${formatNumber(it)} kWh" } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        // 主数字是长期综合能耗，用户仍需要一眼看到“最近一周是好是坏”。
        // 这里只放最新周与环比；完整均值/柱图在下方“能耗趋势”卡片。
        val weekly = remember(report.weeklyTrend, nowMs) {
            weeklyInsight(report.weeklyTrend.map { it.copy(label = weekLabel(it, nowMs)) })
        }
        if (weekly != null) {
            Spacer(Modifier.height(12.dp))
            WeeklyHeroHint(weekly)
        }
    }
}

@Composable
private fun WeeklyHeroHint(insight: WeeklyInsight) {
    val delta = insight.delta
    val previous = insight.previous
    Text(
        buildString {
            append("${insight.current.label} ${formatNumber(insight.current.value)} kWh/100km")
            if (previous != null && delta != null) {
                append(" · ")
                append(
                    if (delta == 0.0) {
                        "与${previous.label}持平"
                    } else {
                        "较${previous.label} ${if (delta > 0.0) "+" else "−"}${formatNumber(abs(delta))}"
                    },
                )
            }
        },
        style = MaterialTheme.typography.labelSmall,
        color = when {
            delta != null && delta < 0.0 -> MilanSuccess
            delta != null && delta > 0.0 -> MilanWarning
            else -> Faint
        },
    )
}

@Composable
internal fun HeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Faint)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SectionCard(
    title: String,
    subtitle: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(MilanSurface)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) {
                Spacer(Modifier.width(12.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Faint,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
internal fun ColumnScope.FactRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Muted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun Divider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(0xFF23262B)),
    )
}

@Composable
internal fun ReportSections(report: EnergyReport, state: DataUiState, onToggleRawFields: () -> Unit) {
    if (report.composition.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        EnergyBreakdownCard(report)
    }
    Spacer(Modifier.height(14.dp))
    SectionCard(title = "车辆累计", subtitle = null) {
        FactRow(MileageCaliber.SERVER_TOTAL.label, formatKm(report.totalMileageKm))
        FactRow("累计能耗 · 车端累计", report.cumulativeEnergyKwh?.let { "${formatNumber(it)} kWh" } ?: "—")
        report.deliveryDays?.let { FactRow("提车天数", "$it 天") }
        // rankLabel 现在是 :core 的公开属性，跨模块不能智能转换，先取局部值。
        report.rankLabel?.let { FactRow("能耗排名", it) }
        // 只有和服务端口径不一致时才标出来，避免正常状态下多一行噪音。
        if (state.sourceQuality != EnergyDataQuality.REMOTE_FULL || state.reportStale) {
            FactRow(
                "数据来源",
                if (state.reportStale) {
                    "上次成功获取（${relativeTime(state.loadedAtMs, state.nowMs)}）"
                } else {
                    state.sourceQuality.sourceLabel
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        Divider()
        Spacer(Modifier.height(10.dp))
        MileageConsistencyNote(state.mileage)
    }
    if (report.rawFields.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        // 展开状态由 ViewModel 持有（DataIntent.ToggleRawFields）：以前用 remember，
        // 切一次页面就收回，用户每次都要重新点开。
        RawFields(
            report = report,
            expanded = state.rawFieldsVisible,
            onToggle = onToggleRawFields,
        )
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "更新于 ${timeText(report.capturedAtMs)}",
        style = MaterialTheme.typography.labelSmall,
        color = Faint,
    )
}

/**
 * 总里程口径说明：同时摆出 App 车况与接口读数，并明确"这次能不能下结论"。
 *
 * 不在这里选一个"更可信"的数字：一旦选边，另一侧就重新变成不可见的分叉。
 */
@Composable
internal fun MileageConsistencyNote(mileage: MileageComparison) {
    val needsAttention = mileage.status == MileageAlignment.DIVERGENT ||
        mileage.status == MileageAlignment.NOT_ALIGNED
    Text(
        MileageConsistencyCopy.headline(mileage),
        style = MaterialTheme.typography.labelSmall,
        color = if (needsAttention) MilanWarning else Faint,
    )
    val values = MileageConsistencyCopy.values(mileage)
    if (values.isNotBlank()) {
        Spacer(Modifier.height(4.dp))
        Text(values, style = MaterialTheme.typography.labelSmall, color = Faint)
    }
    val times = listOfNotNull(
        mileage.vehicleAtMs?.takeIf { it > 0 }?.let { "App 车况 ${timeText(it)}" },
        mileage.serverAtMs?.takeIf { it > 0 }?.let { "接口取数 ${timeText(it)}" },
    ).joinToString(" · ")
    if (times.isNotBlank()) {
        Spacer(Modifier.height(4.dp))
        Text(times, style = MaterialTheme.typography.labelSmall, color = Faint)
    }
}

@Composable
internal fun RawFields(report: EnergyReport, expanded: Boolean, onToggle: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(Color(0xFF121417))
            .clickable(onClick = onToggle)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "原始字段 ${report.rawFields.size} 项",
                style = MaterialTheme.typography.labelMedium,
                color = Faint,
                modifier = Modifier.weight(1f),
            )
            Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelSmall, color = Accent)
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            report.rawFields.forEach { (fieldName, value) ->
                key(fieldName) {
                    Text(
                        "$fieldName = $value",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF9AA0A8),
                    )
                }
            }
        }
    }
}
