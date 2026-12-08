package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.ChargeState
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.domain.ControlCapability
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.components.ControlTile
import com.milan.b01.ui.components.Metric
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSuccessText
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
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
 * 充电进度条：和 Hero 的电量条同一套画法，去掉 Material 默认进度条末端的停靠点。
 */
@Composable
private fun ChargeProgress(progress: Float) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(MilanText.copy(alpha = 0.12f))
            .drawBehind {
                val width = (size.width * progress).coerceIn(0f, size.width)
                drawRoundRect(
                    color = MilanSuccess,
                    size = Size(width, size.height),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                )
            },
    )
}

/**
 * 充电分区：一张能量卡。
 *
 * 特斯拉 App 的充电页只有一个主角（电量/剩余时间）、一条进度和三个电气指标；
 * 这里不再拆“详情卡 + 控制卡”，也不再给指标套深色格子。
 */
@Composable
internal fun ChargeCard(
    status: VehicleStatus,
    vehicle: Vehicle? = null,
    gate: ControlGate,
    wide: Boolean,
    onControl: (ControlCommand) -> Unit,
) {
    val showDetail = shouldShowChargeDetail(status.chargeState)
    val primaryLabel = chargePrimaryLabel(status.chargeState)
    val primary = ControlCommands.byLabel(primaryLabel)
    val unlock: ControlCommand = ControlCommands[CommandKey.Static.CHARGE_GUN_UNLOCK]
    val primaryEnabled = gate.isOpen && primary != null &&
        primaryLabel !in chargeDisabledLabels(status.chargeState)

    MilanCard(padding = HomeDensity.card) {
        HomeCardHead(icon = MilanIconKind.Bolt, title = "充电")
        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                MetricBaseline(
                    value = status.soc?.let { "${it.toInt()}" } ?: "--",
                    // 30sp 的中号数字用 displaySmall（Normal 字重），不用 Light 的 displayMedium 缩小。
                    valueStyle = MaterialTheme.typography.displaySmall,
                    unit = "%",
                    unitColor = MilanTertiary,
                )
                Text(
                    if (status.isCharging) chargeDetail(status) else status.chargeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.isCharging) MilanSuccessText else MilanSecondary,
                )
                // 快/慢充、插枪、充满、健康充电：都是官方独立信号位，缺键就不显示这一行。
                val tags = remember(status.signals) { chargeTags(status) }
                if (tags.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        tags.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanTertiary,
                    )
                }
            }
            if (status.rangeKm != null) {
                Column(horizontalAlignment = Alignment.End) {
                    // 续航是这张卡里的**次级数值**，不能降到 caption 字号：
                    // 它和电量是同一类事实（都要能一眼读出数字），只是主次低一档。
                    // 13sp 的 labelMedium 在 30sp 的 55% 旁边已经读不成数值了。
                    MetricBaseline(
                        value = "${status.rangeKm.toInt()}",
                        valueStyle = MaterialTheme.typography.displaySmall.copy(
                            fontSize = MilanTextSize.MetricSmall,
                            lineHeight = 28.sp,
                        ),
                        valueColor = MilanSecondary,
                        unit = "km",
                        unitColor = MilanTertiary,
                    )
                    Text("剩余续航", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
                }
            }
        }

        if (status.isCharging && status.soc != null) {
            Spacer(Modifier.height(10.dp))
            ChargeProgress((status.soc / 100.0).toFloat().coerceIn(0f, 1f))
        }

        if (showDetail) {
            Spacer(Modifier.height(14.dp))
            Row {
                Metric("充电功率", chargePowerText(status), Modifier.weight(1f))
                Metric("电池电压", batteryVoltageText(status), Modifier.weight(1f))
                Metric("电池温度", batteryTempText(status), Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(14.dp))
        ControlTile(
            label = primary?.label ?: primaryLabel,
            busy = primary != null && gate.busyWith(primary),
            enabled = primaryEnabled,
            emphasized = primaryEnabled,
            modifier = Modifier.fillMaxWidth(),
            onClick = { primary?.let(onControl) },
        )
        Spacer(Modifier.height(2.dp))
        TextButton(
            onClick = { onControl(unlock) },
            enabled = gate.isOpen,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "解锁充电枪",
                style = MaterialTheme.typography.labelMedium,
                color = if (gate.isOpen) MilanSecondary else MilanTertiary,
            )
        }
        // 电池预热只在车端上报 `batteryThermalRequest` 时出现：无热管理请求位的车型不显示入口。
        if (ControlCapability.batteryPreheat(status, vehicle)) {
            val preheatOn = batteryPreheatActive(status)
            val preheatCommand = preheatOn?.let {
                ControlCommands[if (it) CommandKey.Static.BATTERY_PREHEAT_OFF else CommandKey.Static.BATTERY_PREHEAT_ON]
            }
            val preheatBusy = preheatCommand != null && gate.busyWith(preheatCommand)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MilanCardIcon(
                    MilanIconKind.Battery,
                    size = 16.dp,
                    tint = if (preheatOn == true) MilanText else MilanSecondary,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "电池预热",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MilanText,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (preheatBusy) {
                        "处理中…"
                    } else {
                        when (preheatOn) {
                            true -> "预热中"
                            false -> "已关闭"
                            null -> "状态未知"
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = preheatOn == true,
                    onCheckedChange = { checked ->
                        if (gate.isOpen) {
                            onControl(
                                ControlCommands[if (checked) CommandKey.Static.BATTERY_PREHEAT_ON else CommandKey.Static.BATTERY_PREHEAT_OFF],
                            )
                        }
                    },
                    enabled = gate.isOpen && preheatCommand != null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MilanBackground,
                        checkedTrackColor = MilanText,
                        uncheckedThumbColor = MilanSecondary,
                        uncheckedTrackColor = MilanSurfaceHigh,
                        uncheckedBorderColor = MilanBorder,
                    ),
                )
            }
        }
    }
}
