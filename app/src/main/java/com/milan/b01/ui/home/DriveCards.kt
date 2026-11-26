package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.components.Metric
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanText

/**
 * 车辆分区：一张“行驶数据”卡 + 一张“四轮胎压”卡，外加可折叠的原始信号诊断。
 *
 * 驻车时不再让 0 km/h 和 P 挡各占一列：只留一行“已驻车 · P 挡 · 总里程”，
 * 把高度让给真正需要看的胎压；行驶中才展开车速/挡位/里程三列。
 * 原始信号只在“车辆状态”展开后出现，且默认收起，不占首屏高度。
 */
@Composable
internal fun VehicleFacts(status: VehicleStatus, wide: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(HomeDensity.gap)) {
        if (wide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HomeDensity.gap),
            ) {
                Box(Modifier.weight(1f)) { DriveDataCard(status) }
                Box(Modifier.weight(1f)) { TirePressureCard(status) }
            }
        } else {
            DriveDataCard(status)
            TirePressureCard(status)
        }
        // C 方案诊断入口：只在“车辆状态”展开后出现，不占首屏；
        // RawSignals 自己默认折叠，用户需要核对未映射数字信号时再点开。
        if (status.signals.isNotEmpty()) {
            RawSignals(status)
        }
    }
}

@Composable
private fun DriveDataCard(status: VehicleStatus) {
    MilanCard(padding = HomeDensity.card) {
        if (isParked(status)) {
            HomeCardHead(MilanIconKind.Chart, "行驶数据", trailing = "已驻车")
            Spacer(Modifier.height(HomeDensity.head))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MilanCardIcon(MilanIconKind.Car, size = 14.dp, tint = MilanSecondary)
                Spacer(Modifier.width(6.dp))
                Text(
                    gearText(status.gear),
                    style = MaterialTheme.typography.titleMedium,
                    color = MilanText,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    odometerText(status),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MilanSecondary,
                )
            }
        } else {
            HomeCardHead(MilanIconKind.Chart, "行驶数据")
            Spacer(Modifier.height(HomeDensity.head))
            Row {
                Metric(
                    "车速",
                    status.speedKmh?.let { "${it.toInt()} km/h" } ?: "--",
                    Modifier.weight(1f),
                )
                Metric("档位", gearText(status.gear), Modifier.weight(1f))
                Metric("总里程", odometerText(status), Modifier.weight(1f))
            }
        }
    }
}
