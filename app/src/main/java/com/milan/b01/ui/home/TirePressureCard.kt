package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import java.util.Locale
import com.milan.b01.ui.theme.MilanText

/**
 * 四轮胎压：只回答“四个轮位各是多少”，不再把电池电压/温度塞进同一张卡。
 * 胎压能判断的是数据是否齐全；没有阈值依据时，不推断“正常/异常”。
 */
@Composable
internal fun TirePressureCard(status: VehicleStatus) {
    val summary = tyreHealthSummary(status)
    MilanCard(padding = HomeDensity.card) {
        HomeCardHead(
            icon = MilanIconKind.Tire,
            title = "四轮胎压",
            // 4/4 是数据完整度，不是健康结论；完整时不占一行，缺项时才提示。
            trailing = summary.takeIf { it != "4/4 已上报" },
        )
        Spacer(Modifier.height(HomeDensity.head))
        Row(horizontalArrangement = Arrangement.spacedBy(HomeDensity.row)) {
            TyreCell("左前", status.tyrePressures.getOrNull(0), Modifier.weight(1f))
            TyreCell("右前", status.tyrePressures.getOrNull(1), Modifier.weight(1f))
        }
        Spacer(Modifier.height(HomeDensity.row))
        Row(horizontalArrangement = Arrangement.spacedBy(HomeDensity.row)) {
            TyreCell("左后", status.tyrePressures.getOrNull(2), Modifier.weight(1f))
            TyreCell("右后", status.tyrePressures.getOrNull(3), Modifier.weight(1f))
        }
    }
}

@Composable
private fun TyreCell(label: String, raw: Double?, modifier: Modifier = Modifier) {
    val pressure = StatusMapper.normalisePressure(raw)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(MilanSurfaceHigh)
            .padding(horizontal = HomeDensity.cellHorizontal, vertical = HomeDensity.cellVertical),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MilanSecondary)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                pressure?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = if (pressure != null) MilanText else MilanTertiary,
            )
            if (pressure != null) {
                Text(
                    "bar",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                    modifier = Modifier.padding(start = 3.dp, bottom = 2.dp),
                )
            }
        }
    }
}

/** 只报“几个轮位有数据”，不把 2.5 bar 推断成健康或异常。 */
internal fun tyreHealthSummary(status: VehicleStatus): String {
    val known = status.tyrePressures.count { StatusMapper.normalisePressure(it) != null }
    return when (known) {
        0 -> "暂无数据"
        4 -> "4/4 已上报"
        else -> "$known/4 已上报"
    }
}
