package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.milan.b01.data.ClimateStatus
import com.milan.b01.data.SeatClimate
import com.milan.b01.protocol.ClimateMode
import com.milan.b01.protocol.ClimateSpec
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.protocol.SeatKind
import com.milan.b01.protocol.SeatPosition
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary

/**
 * 精确设定空调。
 *
 * 这是 0.9.5 参考 App 的座舱面板里最值得抄的一件：目标温度与风量是连续量，
 * 只给「开/关 + 极速三档」等于逼用户在 24°C 和 18/32°C 之间跳。
 *
 * 三个下拉都不做模糊输入：温度 16..32、风量 1..7、模式四选一，
 * 参数在进入 [ControlCommands] 前已经夹在协议允许范围内。
 */
@Composable
internal fun ClimateControlDialog(
    climate: ClimateStatus,
    onDismiss: () -> Unit,
    onConfirm: (ControlCommand) -> Unit,
) {
    var temperature by remember { mutableIntStateOf(climate.setTempC?.toInt()?.coerceIn(16, 32) ?: 24) }
    var fan by remember { mutableIntStateOf(climate.fanLevel ?: 3) }
    var mode by remember { mutableStateOf(climate.defaultMode()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            backgroundBlurRadius = 24.dp,
            windowShape = RoundedCornerShape(MilanRadius.sheet),
        ),
        shape = RoundedCornerShape(MilanRadius.sheet),
        containerColor = MilanSurface,
        title = { Text("精确设定空调", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    "温度与风量按车端协议下发；当前空调关闭时，下发后会开启。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanSecondary,
                )
                Spacer(Modifier.height(18.dp))
                DialogLabel("温度")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepButton("−", enabled = temperature > 16) { temperature-- }
                    Text(
                        "$temperature°C",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium),
                        color = MilanPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    StepButton("+", enabled = temperature < 32) { temperature++ }
                }
                Spacer(Modifier.height(16.dp))
                DialogLabel("风量")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..7).forEach { level ->
                        ChoicePill(
                            text = "$level",
                            selected = fan == level,
                            modifier = Modifier.weight(1f),
                            onClick = { fan = level },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                DialogLabel("模式")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ClimateMode.entries.forEach { candidate ->
                        ChoicePill(
                            text = candidate.label,
                            selected = mode == candidate,
                            modifier = Modifier.weight(1f),
                            onClick = { mode = candidate },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        ControlCommands.climate(
                            ClimateSpec(temperature, fan, mode),
                        ),
                    )
                },
            ) {
                Text("下发", color = MilanPrimary, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = MilanSecondary) }
        },
    )
}

/**
 * 单座椅控：一次只改一个位置、一种功能。
 *
 * 0.9.5 支持多选后批量提交、部分成功；MILAN 主动删掉这层复杂度——
 * 控车队列本来一次只允许一条指令，多选只会制造“部分成功”的假象。
 */
@Composable
internal fun SeatControlDialog(
    position: SeatPosition,
    seat: SeatClimate?,
    onDismiss: () -> Unit,
    onConfirm: (ControlCommand) -> Unit,
) {
    val currentSeat = seat ?: return
    val heatSupported = currentSeat.heatLevel != null
    val ventSupported = currentSeat.ventLevel != null
    if (!heatSupported && !ventSupported) return
    val initialKind = when {
        (currentSeat.heatLevel ?: 0) > 0 -> SeatKind.HEAT
        (currentSeat.ventLevel ?: 0) > 0 -> SeatKind.VENT
        heatSupported -> SeatKind.HEAT
        else -> SeatKind.VENT
    }
    var kind by remember(position) { mutableStateOf(initialKind) }
    var level by remember(position, kind) {
        mutableIntStateOf(currentSeat.levelOf(kind) ?: 0)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            backgroundBlurRadius = 24.dp,
            windowShape = RoundedCornerShape(MilanRadius.sheet),
        ),
        shape = RoundedCornerShape(MilanRadius.sheet),
        containerColor = MilanSurface,
        title = { Text("${position.label}座椅", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    if (heatSupported && ventSupported) {
                        "加热与通风共用一套档位；一次只下发一个功能。"
                    } else {
                        "该车只上报了${if (heatSupported) "加热" else "通风"}信号，不展示未验证的功能。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanSecondary,
                )
                Spacer(Modifier.height(16.dp))
                if (heatSupported || ventSupported) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (heatSupported) {
                            ChoicePill(
                                text = SeatKind.HEAT.label,
                                selected = kind == SeatKind.HEAT,
                                modifier = Modifier.weight(1f),
                                onClick = { kind = SeatKind.HEAT },
                            )
                        }
                        if (ventSupported) {
                            ChoicePill(
                                text = SeatKind.VENT.label,
                                selected = kind == SeatKind.VENT,
                                modifier = Modifier.weight(1f),
                                onClick = { kind = SeatKind.VENT },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (0..3).forEach { candidate ->
                        ChoicePill(
                            text = if (candidate == 0) "关" else "$candidate 档",
                            selected = level == candidate,
                            modifier = Modifier.weight(1f),
                            onClick = { level = candidate },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(ControlCommands.seat(position, kind, level)) },
            ) {
                Text("下发", color = MilanPrimary, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = MilanSecondary) }
        },
    )
}

@Composable
private fun DialogLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun StepButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(MilanSurfaceHigh)
            .border(1.dp, MilanBorder, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) MilanPrimary else MilanTertiary,
        )
    }
}

@Composable
private fun ChoicePill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(MilanRadius.field)
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .background(if (selected) MilanSurfaceHigh else MilanSurface)
            .border(1.dp, if (selected) MilanBorder else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MilanPrimary else MilanSecondary,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/** 当前模式只从已知信号推断；看不出来时回到“自动”，不冒充上次手动设置。 */
private fun ClimateStatus.defaultMode(): ClimateMode = when {
    auto == true -> ClimateMode.AUTO
    thermalLabel == "制冷" -> ClimateMode.COOL
    thermalLabel == "制热" -> ClimateMode.HEAT
    thermalLabel == "通风" -> ClimateMode.VENT
    else -> ClimateMode.AUTO
}
