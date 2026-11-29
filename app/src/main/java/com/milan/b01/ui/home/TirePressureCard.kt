package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanWarningText
import java.util.Locale
import com.milan.b01.ui.theme.MilanText

/**
 * 四轮胎压：一行四个读数，不再用 2×2 深色格子。
 * 胎压能判断的是数据是否齐全；没有阈值依据时，不推断“正常/异常”。
 */
@Composable
internal fun TyreSummary(status: VehicleStatus, modifier: Modifier = Modifier) {
    val summary = tyreHealthSummary(status)
    val alertCount = listOf(
        "leftFrontTirePressureState",
        "rightFrontTirePressureState",
        "leftRearTirePressureState",
        "rightRearTirePressureState",
    ).count { tyreAlertLabel(status.signals[it]) != null }
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MilanCardIcon(MilanIconKind.Tire, size = 13.dp, tint = MilanTertiary)
            Spacer(Modifier.width(5.dp))
            Text(
                "胎压",
                style = MaterialTheme.typography.labelSmall,
                color = MilanTertiary,
                modifier = Modifier.weight(1f),
            )
            // 告警位优先：车端说欠压/过压就该报警，而不是继续数“几项已上报”。
            when {
                alertCount > 0 -> Text(
                    "$alertCount 轮告警",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanWarningText,
                )
                // 4/4 是数据完整度，不是健康结论；完整时不占一行，缺项时才提示。
                summary != "4/4 已上报" -> Text(
                    summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(HomeDensity.row)) {
            TyreReadout(
                "左前",
                status.tyrePressures.getOrNull(0),
                tyreAlertLabel(status.signals["leftFrontTirePressureState"]),
                Modifier.weight(1f),
            )
            TyreReadout(
                "右前",
                status.tyrePressures.getOrNull(1),
                tyreAlertLabel(status.signals["rightFrontTirePressureState"]),
                Modifier.weight(1f),
            )
            TyreReadout(
                "左后",
                status.tyrePressures.getOrNull(2),
                tyreAlertLabel(status.signals["leftRearTirePressureState"]),
                Modifier.weight(1f),
            )
            TyreReadout(
                "右后",
                status.tyrePressures.getOrNull(3),
                tyreAlertLabel(status.signals["rightRearTirePressureState"]),
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TyreReadout(label: String, raw: Double?, alert: String?, modifier: Modifier = Modifier) {
    val pressure = StatusMapper.normalisePressure(raw)
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                pressure?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = when {
                    alert != null -> MilanWarningText
                    pressure != null -> MilanText
                    else -> MilanTertiary
                },
            )
            if (pressure != null) {
                Text(
                    "bar",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                    modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
                )
            }
        }
        // 告警来自车端胎压状态位（0 正常/1 欠压/2 过压），不是本地阈值推断。
        if (alert != null) {
            Text(
                alert,
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarningText,
            )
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
