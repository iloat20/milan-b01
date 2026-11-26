package com.milan.b01.ui.data

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.milan.b01.data.ServerTrip

/**
 * 行程摘要卡：只展示云端逐段行程能直接证实的两项。
 *
 * 标题不叫“驾驶行为”：急加速/急刹/怠速不在云端记录里，当前没有连续车速样本，
 * 不能用一个更大的名字承诺没有的数据。标签直接写“含停车”，不再把口径藏在脚注里。
 */
@Composable
internal fun TripSummaryCard(trips: List<ServerTrip>) {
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
    }
}
