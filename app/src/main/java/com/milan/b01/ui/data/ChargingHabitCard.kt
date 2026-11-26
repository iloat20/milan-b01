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
 */
@Composable
internal fun ChargingHabitCard(state: DataUiState) {
    val summary = remember(state.serverSessions) { chargingHabitSummary(state.serverSessions) }
        ?: return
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
                label = "平均功率",
                value = summary.averagePowerKw?.let { "${formatNumber(it)} kW" } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                label = "充电天数",
                value = "${summary.chargingDays} 天",
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "平均时长",
                value = durationText(summary.averageDurationMs),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        FactRow("慢充", "${summary.acCount} 次 · ${formatNumber(summary.acEnergyKwh)} kWh")
        FactRow("快充", "${summary.dcCount} 次 · ${formatNumber(summary.dcEnergyKwh)} kWh")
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
            "以上由充电记录的起止时间与枪端电量直接计算，不含估算。时段按开始时刻划分：夜间 0–6、上午 6–12、下午 12–18、晚间 18–24。",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )
    }
}
