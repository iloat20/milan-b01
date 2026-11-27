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
import com.milan.b01.protocol.ClimateMode
import com.milan.b01.protocol.ClimateSpec
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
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
