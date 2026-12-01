package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.components.Metric
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanTextSize

/**
 * 车辆分区：一张卡片同时回答“挡位/里程”和“四轮胎压”。
 *
 * 旧版把两件事拆成两张卡、胎压再套 2×2 深色格子，信息被容器切碎；
 * 现在用一条留白分组，主读数大、单位小，和特斯拉 App 的车辆摘要一致。
 */
@Composable
internal fun VehicleFacts(
    status: VehicleStatus,
    wide: Boolean = false,
    sinceChargeKm: Double? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(HomeDensity.gap)) {
        MilanCard(padding = HomeDensity.card) {
            HomeCardHead(
                icon = MilanIconKind.Chart,
                title = "车辆",
                trailing = if (isParked(status)) "已驻车" else null,
            )
            Spacer(Modifier.height(12.dp))
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    DriveSummary(status, sinceChargeKm, Modifier.weight(1f))
                    TyreSummary(status, Modifier.weight(1f))
                }
            } else {
                DriveSummary(status, sinceChargeKm)
                Spacer(Modifier.height(18.dp))
                TyreSummary(status)
            }
        }
        // C 方案诊断入口：只在“车辆状态”展开后出现，不占首屏；
        // RawSignals 自己默认折叠，用户需要核对未映射数字信号时再点开。
        if (status.signals.isNotEmpty()) {
            RawSignals(status)
        }
    }
}

@Composable
private fun DriveSummary(
    status: VehicleStatus,
    sinceChargeKm: Double?,
    modifier: Modifier = Modifier,
) {
    if (isParked(status)) {
        val gear = gearText(status.gear)
        val gearLetter = gear.removeSuffix(" 挡")
        Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        gearLetter,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = MilanTextSize.MetricLarge,
                            fontWeight = FontWeight.Light,
                            letterSpacing = (-1).sp,
                        ),
                        color = MilanText,
                    )
                    if (gearLetter != "--") {
                        Text(
                            "挡",
                            style = MaterialTheme.typography.labelSmall,
                            color = MilanTertiary,
                            modifier = Modifier.padding(start = 3.dp, bottom = 6.dp),
                        )
                    }
                }
                Text("当前挡位", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    sinceChargeValue(sinceChargeKm),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Medium,
                    color = MilanText,
                )
                Text("自充电后", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
            }
        }
    } else {
        Row(modifier = modifier.fillMaxWidth()) {
            Metric(
                "车速",
                status.speedKmh?.let { "${it.toInt()} km/h" } ?: "--",
                Modifier.weight(1f),
            )
            Metric("挡位", gearText(status.gear), Modifier.weight(1f))
            Metric("自充电后", sinceChargeValue(sinceChargeKm), Modifier.weight(1f))
        }
    }
}
