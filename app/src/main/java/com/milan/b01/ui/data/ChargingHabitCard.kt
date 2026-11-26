package com.milan.b01.ui.data

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.theme.MilanText

/**
 * 充电习惯：从服务端记录直接算出的均值、快慢充结构与时段分布。
 *
 * 放在“充电记录”列表之前：用户先看到结论，再往下翻每一次的明细。
 * 只有一次记录时不显示本卡：单次样本没有“习惯”可言，平均单次/结构/时段全部退化成同一条记录，
 * 只会把唯一的充电事实重复两遍。
 */
@Composable
internal fun ChargingHabitCard(state: DataUiState) {
    val summary = remember(state.serverSessions, state.windowDays) {
        chargingHabitSummary(state.serverSessions, windowDays = state.windowDays)
    } ?: return
    SectionCard(
        title = "充电习惯",
        subtitle = "近 ${state.windowDays} 天 ${summary.count} 次",
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                label = "平均单次",
                value = "${formatNumber(summary.averageEnergyKwh)} kWh",
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "平均间隔",
                value = intervalText(summary.averageIntervalDays),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                label = "平均时长",
                value = durationText(summary.averageDurationMs),
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "有充电天数",
                value = "${summary.chargingDays} 天",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        FactRow("慢充", kindText(summary.acCount, summary.acEnergyKwh, summary.acAverageKw))
        FactRow("快充", kindText(summary.dcCount, summary.dcEnergyKwh, summary.dcAverageKw))
        if (summary.unknownCount > 0) {
            FactRow("类型未知", "${summary.unknownCount} 次")
        }
        FactRow(
            "最大单次",
            "${formatNumber(summary.largestSession.energyKwh)} kWh · ${dayText(summary.largestSession.startMs)}",
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "充电开始时段",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            summary.timeBuckets.forEach { bucket ->
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${bucket.count}",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (bucket.count > 0) MilanText else Faint,
                    )
                    Text(
                        bucket.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Faint,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "按充电记录起止时间与枪端电量直接统计；时段按开始时刻划分（0–6 / 6–12 / 12–18 / 18–24 点）。",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )
    }
}

/** “多久充一次”：不足一天换成小时，避免出现 “0.5 天/次” 这种反直觉读数。 */
internal fun intervalText(days: Double?): String = when {
    days == null || !days.isFinite() -> "—"
    days < 1.0 -> "约 ${formatNumber(days * 24, 0)} 小时/次"
    else -> "${formatNumber(days)} 天/次"
}

/** 单一充电类型的结构与功率：没有记录时只说“0 次”，不摆一排 0 kWh / — kW。 */
private fun kindText(count: Int, energyKwh: Double, averageKw: Double?): String {
    if (count == 0) return "0 次"
    return listOfNotNull(
        "$count 次",
        "${formatNumber(energyKwh)} kWh",
        averageKw?.let { "均 ${formatNumber(it)} kW" },
    ).joinToString(" · ")
}
