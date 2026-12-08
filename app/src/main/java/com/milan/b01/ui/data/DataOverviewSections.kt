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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        // 单位与主数值按**基线**对齐，而不是靠"底部留 12dp"凑：数字换字号、换字体、
        // 换回退字体时，基线对齐仍然成立，padding 凑出来的位置会漂。
        Row {
            Text(
                report.derivedAverageConsumption?.let { formatNumber(it) } ?: "—",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = MilanTextSize.Hero,
                    // 这里覆盖了 displayMedium 的字号（42→54），行高必须跟着放大，
                    // 否则行盒比字形矮，基线位置会随字体回退而变。
                    lineHeight = 60.sp,
                    // 字重沿用 displayMedium 的 Light：首页所有 ≥40sp 的大数字统一用 Light，
                    // <40sp 的中号数字走 displaySmall（Normal），不再各卡各定一个字重。
                    fontFeatureSettings = "tnum",
                ),
                color = MilanText,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                "kWh/100km",
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                modifier = Modifier.alignByBaseline(),
            )
        }
        // 主数值到下方两个指标：16dp 时视觉重心被压在下半部（数字上方只有 10dp）。
        // 放到 20dp 与卡片 22dp 内边距成比例，上下呼吸才对称。
        Spacer(Modifier.height(20.dp))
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
