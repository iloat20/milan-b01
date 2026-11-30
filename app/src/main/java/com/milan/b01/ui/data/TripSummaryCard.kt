package com.milan.b01.ui.data

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.data.ServerTrip

/**
 * 行程摘要卡：先给"近 N 段"的均值，再给全部逐段明细。
 *
 * 标题不叫“驾驶行为”：急加速/急刹/怠速不在云端记录里，当前没有连续车速样本，
 * 不能用一个更大的名字承诺没有的数据。标签直接写“含停车”，不再把口径藏在脚注里。
 *
 * 明细默认折叠：一天三四段行程就能把数据页拉长两屏；展开后按时间倒序铺完全部。
 * 每段只展示服务端真的给了的字段（能耗、最高车速、起止 SOC/续航、起终地址都可能为 null）。
 */
@Composable
internal fun TripSummaryCard(
    trips: List<ServerTrip>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    if (trips.isEmpty()) {
        // 空态也要占位：否则“没有行程”和“卡片被删了”在界面上长得一样。
        Spacer(Modifier.height(14.dp))
        SectionCard(title = "行程摘要", subtitle = "云端逐段") {
            Text(
                "云端暂未返回逐段行程。这个接口有时只给每日里程，逐段明细要等车端下一次上报；下拉刷新可重试。",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
        return
    }
    val summary = remember(trips) { summarizeDriving(trips) } ?: return
    Spacer(Modifier.height(14.dp))
    SectionCard(
        title = "行程摘要",
        subtitle = "云端逐段 · ${summary.tripCount} 段",
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                label = "平均车速（含停车）",
                value = summary.averageSpeedKmh?.let { "${formatNumber(it, 0)} km/h" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "最高车速",
                value = summary.maxSpeedKmh?.let { "${formatNumber(it, 0)} km/h" } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        FactRow("近 ${summary.tripCount} 段里程", "${formatNumber(summary.totalDistanceKm)} km")
        summary.latestTripAtMs?.let { atMs ->
            FactRow(
                "最近一段",
                buildString {
                    append(dayText(atMs))
                    append(" · ")
                    append(formatNumber(summary.latestDistanceKm ?: 0.0))
                    append(" km")
                    append(" · ")
                    append(durationText(summary.latestDurationMs))
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "平均车速按云端里程 ÷ 起止时长计算，含停车等待；急加速/急刹/怠速需要车端高频采样，当前不展示。",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )

        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onToggle) {
            Text(
                if (expanded) "收起 ${trips.size} 段行程" else "查看全部 ${trips.size} 段行程",
                color = Accent,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (expanded) {
            trips.forEach { trip ->
                TripRow(trip)
            }
        }
    }
}

/**
 * 一段行程的明细：时间 → 里程/时长 → 能耗 → 电量与续航 → 起终地址。
 *
 * 只画非空字段；某一行全部为空时整行不出现，不摆一串"—"。
 */
@Composable
private fun TripRow(trip: ServerTrip) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(
            buildString {
                append(dayText(trip.startMs))
                append(" ")
                append(timeText(trip.startMs))
                append("–")
                append(timeText(trip.endMs))
                append(" · ")
                append(formatNumber(trip.distanceKm))
                append(" km")
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        val secondary = listOfNotNull(
            durationText(trip.durationMs),
            trip.energyKwh?.let { "${formatNumber(it)} kWh" },
            trip.efficiencyKwhPer100Km?.let { "${formatNumber(it)} kWh/100km" },
            trip.maxSpeedKmh?.let { "最高 ${formatNumber(it, 0)} km/h" },
        )
        if (secondary.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                secondary.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
        // 跨模块的 nullable 属性无法智能转换，先落到本地变量再判空。
        val startSoc = trip.startSoc
        val endSoc = trip.endSoc
        val startRange = trip.startRangeKm
        val endRange = trip.endRangeKm
        val battery = listOfNotNull(
            if (startSoc != null && endSoc != null) {
                "电量 ${formatNumber(startSoc, 0)}% → ${formatNumber(endSoc, 0)}%"
            } else {
                null
            },
            if (startRange != null && endRange != null) {
                "续航 ${formatNumber(startRange, 0)} → ${formatNumber(endRange, 0)} km"
            } else {
                null
            },
        )
        if (battery.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                battery.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
        val route = listOfNotNull(
            trip.startAddress?.takeIf { it.isNotBlank() }?.let { "起 $it" },
            trip.endAddress?.takeIf { it.isNotBlank() }?.let { "终 $it" },
        )
        if (route.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                route.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
    }
}
