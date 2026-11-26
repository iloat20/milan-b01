package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.ChargeState
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.components.ControlTile
import com.milan.b01.ui.components.Metric
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanSuccessText
import com.milan.b01.ui.theme.MilanTextSize

/**
 * 充电动作的互斥规则：充电中只能停止，未充电状态只能开始，状态未知两个都不放行。
 * 抽成纯函数便于单测，避免再出现"充电中禁停止"这种反向置灰。
 */
internal fun chargeDisabledLabels(chargeState: Int?): Set<String> {
    if (!ChargeState.isKnown(chargeState)) return setOf("开始充电", "停止充电")
    return if (chargeState == ChargeState.CHARGING) {
        setOf("开始充电")
    } else {
        setOf("停止充电")
    }
}

/** 唯一主按钮的文案：同一个位置只显示“现在能做的那一个动作”。 */
internal fun chargePrimaryLabel(chargeState: Int?): String = when {
    chargeState == ChargeState.CHARGING -> "停止充电"
    ChargeState.isKnown(chargeState) -> "开始充电"
    else -> "充电状态未知"
}

/** 详情只在“插着枪/刚充满/故障/预约/暂停”时出现；纯未充电不占一张卡。 */
internal fun shouldShowChargeDetail(chargeState: Int?): Boolean =
    chargeState != null && chargeState != ChargeState.IDLE

/**
 * 充电分区 = 状态卡 + 控制卡；纯未充电时只留控制卡。
 */
@Composable
internal fun ChargeCard(
    status: VehicleStatus,
    running: String?,
    wide: Boolean,
    onControl: (ControlCommand) -> Unit,
) {
    val showDetail = shouldShowChargeDetail(status.chargeState)
    if (wide && showDetail) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HomeDensity.gap),
        ) {
            Box(Modifier.weight(1f)) { ChargeStatusCard(status) }
            Box(Modifier.weight(1f)) { ChargeControlCard(status, running, onControl) }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(HomeDensity.gap)) {
            if (showDetail) ChargeStatusCard(status)
            ChargeControlCard(status, running, onControl)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChargeStatusCard(status: VehicleStatus) {
    MilanCard(padding = HomeDensity.card) {
        HomeCardHead(
            icon = MilanIconKind.Bolt,
            title = "充电详情",
            trailing = if (status.isCharging) "充电中" else null,
        )
        Spacer(Modifier.height(HomeDensity.head))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                status.soc?.let { "${it.toInt()}" } ?: "--",
                style = MaterialTheme.typography.displayMedium.copy(fontSize = MilanTextSize.Title),
                color = MilanText,
            )
            Text(
                "%",
                style = MaterialTheme.typography.labelMedium,
                color = MilanTertiary,
                modifier = Modifier.padding(bottom = 4.dp, start = 2.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            chargeDetail(status),
            style = MaterialTheme.typography.bodySmall,
            color = if (status.isCharging) MilanSuccessText else MilanSecondary,
        )
        if (status.isCharging && status.soc != null) {
            Spacer(Modifier.height(8.dp))
            LinearWavyProgressIndicator(
                progress = { (status.soc / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp),
                color = MilanSuccess,
                trackColor = MilanText.copy(alpha = 0.12f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row {
            Metric("充电功率", chargePowerText(status), Modifier.weight(1f))
            Metric("电池电压", batteryVoltageText(status), Modifier.weight(1f))
            Metric("电池温度", batteryTempText(status), Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChargeControlCard(
    status: VehicleStatus,
    running: String?,
    onControl: (ControlCommand) -> Unit,
) {
    val primaryLabel = chargePrimaryLabel(status.chargeState)
    val primary = ControlCommands.byLabel(primaryLabel)
    val unlock = ControlCommands.byLabel("解锁充电枪")
    val primaryEnabled = running == null && primary != null &&
        primaryLabel !in chargeDisabledLabels(status.chargeState)

    MilanCard(padding = HomeDensity.card) {
        HomeCardHead(
            icon = MilanIconKind.Bolt,
            title = "充电控制",
            trailing = status.chargeLabel,
        )
        Spacer(Modifier.height(HomeDensity.head))
        Row(horizontalArrangement = Arrangement.spacedBy(HomeDensity.row)) {
            ControlTile(
                label = primary?.label ?: primaryLabel,
                busy = primary != null && running == primary.label,
                enabled = primaryEnabled,
                emphasized = primaryEnabled,
                modifier = Modifier.weight(1f),
                onClick = { primary?.let(onControl) },
            )
            ControlTile(
                // 卡片宽度固定，5 个字的“解锁充电枪”会折成两行；控制语境下“解锁枪”足够明确。
                label = "解锁枪",
                icon = MilanIconKind.Bolt,
                busy = unlock != null && running == unlock.label,
                enabled = running == null && unlock != null,
                modifier = Modifier.weight(1f),
                onClick = { unlock?.let(onControl) },
            )
        }
    }
}
