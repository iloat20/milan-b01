package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.components.MilanCircleAction
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanTextSize
import com.milan.b01.ui.theme.MilanWarningText

/** 空调圆形键每行的个数：6 个动作排成 3×2，两行等宽，行尾不满也不会把按钮拉宽。 */
private const val COLUMN_ACTIONS = 3

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ClimateCard(
    status: VehicleStatus,
    gate: ControlGate,
    onControl: (ControlCommand) -> Unit,
) {
    val on = acOn(status)
    val setTemp = acTemp(status)
    val climate = remember(status.signals) { StatusMapper.climate(status.signals) }
    var showClimateDialog by remember { mutableStateOf(false) }
    MilanCard(padding = HomeDensity.card) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                MetricBaseline(
                    // 没上报设定温度时不能编一个 24°C：用户会据此以为空调真设在 24 度。
                    value = setTemp?.let { "${it.toInt()}" } ?: "--",
                    // 28sp 的中号数字用 displaySmall（Normal 字重），不用 Light 的 displayMedium 缩小。
                    valueStyle = MaterialTheme.typography.displaySmall.copy(
                        fontSize = MilanTextSize.Value,
                        lineHeight = 34.sp,
                    ),
                    valueColor = if (on == true) MilanText else MilanSecondary,
                    unit = "°C",
                    unitColor = MilanTertiary,
                )
                Text("空调设定温度", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    when (on) {
                        true -> "空调运行中"
                        false -> "空调已关闭"
                        null -> "空调状态未知"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (on == true) MilanText else MilanSecondary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    status.insideTempC?.let { "车内 ${it.toInt()}°C" } ?: "车内温度 未上报",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
                if (on == true) {
                    climate.line?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MilanTertiary,
                        )
                    }
                }
                if (climate.defrost == true) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "前风挡除霜中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanWarningText,
                    )
                }
                // 极速模式有独立运行位（2669/2681）；只看它，不从风量和温度反推。
                val rapid = rapidClimateLabel(status)
                if (rapid != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        rapid,
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanWarningText,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 状态未知时不要猜成“关着”：磁贴路径已经明确拒绝这种猜测，首页必须一致。
        val acCommand = when (on) {
            true -> ControlCommands[CommandKey.Static.AC_OFF]
            false -> ControlCommands[CommandKey.Static.AC_ON]
            null -> null
        }
        val quickCommands = listOf(
            CommandKey.Static.QUICK_COOL,
            CommandKey.Static.QUICK_HEAT,
            CommandKey.Static.QUICK_VENT,
            CommandKey.Static.DEFROST,
            CommandKey.Static.AIR_REFRESH,
        ).map { ControlCommands[it] }
        val tiles = buildList {
            acCommand?.let { add(it) }
            addAll(quickCommands)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            tiles.chunked(COLUMN_ACTIONS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { command ->
                        MilanCircleAction(
                            label = command.label,
                            icon = when (command.label) {
                                "关空调", "开空调" -> MilanIconKind.Power
                                "极速降温" -> MilanIconKind.Cooling
                                "极速升温" -> MilanIconKind.Thermo
                                "极速通风" -> MilanIconKind.Fan
                                "前挡除霜" -> MilanIconKind.Defrost
                                "换气除味" -> MilanIconKind.Refresh
                                else -> MilanIconKind.Power
                            },
                            busy = gate.busyWith(command),
                            enabled = gate.isOpen,
                            active = command == acCommand && on == true,
                            modifier = Modifier.weight(1f),
                            onClick = { onControl(command) },
                        )
                    }
                    // 最后一行不满三个时补等宽占位，避免按钮被拉宽。
                    repeat(COLUMN_ACTIONS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        // 精确设定是 0.9.5 里最有价值的一条：MILAN 过去只能在 24°C 和极速三档之间二选一。
        TextButton(
            onClick = { showClimateDialog = true },
            enabled = gate.isOpen,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "调节温度与风量",
                style = MaterialTheme.typography.labelMedium,
                color = if (gate.isOpen) MilanSecondary else MilanTertiary,
            )
            Spacer(Modifier.width(4.dp))
            MilanIcon(MilanIconKind.Chevron, size = 12.dp, tint = MilanTertiary)
        }
    }
    if (showClimateDialog) {
        ClimateControlDialog(
            climate = climate,
            onDismiss = { showClimateDialog = false },
            onConfirm = { command ->
                showClimateDialog = false
                onControl(command)
            },
        )
    }
}
