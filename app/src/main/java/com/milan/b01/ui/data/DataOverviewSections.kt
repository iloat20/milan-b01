package com.milan.b01.ui.data

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.data.EnergyReport
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanTextSize

/**
 * 首页数据卡：综合能耗 + 两段里程，以及加载 / 失败 / 空态。
 *
 * 全屏数据页已删除，周趋势与图表也一起下线；这里只服务首页「用车数据」折叠卡。
 */

/** 空态 / 错误态 / 加载态。报表非空时首页直接走 [EnergyHero]，不再经过这里。 */
@Composable
internal fun OverviewHero(state: DataUiState, onRetry: () -> Unit) {
    when {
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
internal fun EnergyHero(
    report: EnergyReport,
    nowMs: Long,
    totalLabel: String = "车辆累计",
) {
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
                    fontSize = MilanTextSize.Hero,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = MilanText,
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
                label = totalLabel,
                value = formatKm(report.totalMileageKm),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun HeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Faint)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}
