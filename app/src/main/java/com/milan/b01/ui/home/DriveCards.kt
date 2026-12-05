package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanIconKind

/**
 * 车辆分区：一张卡片只回答四轮胎压。
 *
 * 车速与挡位都不再展示；车辆是否驻车只留在卡头和折叠行文案里。
 */
@Composable
internal fun VehicleFacts(
    status: VehicleStatus,
) {
    Column(verticalArrangement = Arrangement.spacedBy(HomeDensity.gap)) {
        MilanCard(padding = HomeDensity.card) {
            HomeCardHead(
                icon = MilanIconKind.Chart,
                title = "车辆",
                trailing = if (isParked(status)) "已驻车" else null,
            )
            Spacer(Modifier.height(12.dp))
            TyreSummary(status)
        }
        // C 方案诊断入口：只在“车辆状态”展开后出现，不占首屏；
        // RawSignals 自己默认折叠，用户需要核对未映射数字信号时再点开。
        if (status.signals.isNotEmpty()) {
            RawSignals(status)
        }
    }
}
