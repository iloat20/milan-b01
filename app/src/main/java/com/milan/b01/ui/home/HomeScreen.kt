package com.milan.b01.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<ControlCommand?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.start()
        try {
            awaitNever()
        } finally {
            viewModel.stop()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    state.vehicle?.nickname?.ifBlank { "我的 B01" } ?: "我的 B01",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    state.vehicle?.vin?.takeLast(6)?.let { "VIN …$it" } ?: "正在读取车辆",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8A8F98),
                )
            }
            TextButton(onClick = viewModel::refresh, enabled = !state.refreshing) {
                Text(if (state.refreshing) "刷新中" else "刷新")
            }
        }

        Spacer(Modifier.height(20.dp))

        state.status?.let { status ->
            BatteryHero(status)
            Spacer(Modifier.height(16.dp))
            ControlPanel(controlling = state.controlling, onSelect = { pending = it })
            Spacer(Modifier.height(16.dp))
            StatusGrid(status)
            Spacer(Modifier.height(16.dp))
            SignalDebug(status)
        }

        if (state.loading) {
            Spacer(Modifier.height(60.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }

        state.error?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        state.controlMessage?.let { message ->
            Spacer(Modifier.height(16.dp))
            LaunchedEffect(message) {
                kotlinx.coroutines.delay(4_000)
                viewModel.dismissControlMessage()
            }
            Text(
                message,
                color = if (message.contains("失败") || message.contains("错误") || message.contains("密码")) {
                    MaterialTheme.colorScheme.error
                } else {
                    Color(0xFF9CC7FF)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        pending?.let { command ->
            OpPasswordDialog(
                command = command,
                onDismiss = { pending = null },
                onConfirm = { password ->
                    pending = null
                    viewModel.control(command, password)
                },
            )
        }

        if (state.updatedAtMs > 0) {
            Spacer(Modifier.height(16.dp))
            Text(
                "更新于 " + SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(state.updatedAtMs)),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF8A8F98),
            )
        }
    }
}

@Composable
private fun BatteryHero(status: VehicleStatus) {
    val soc = status.soc
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MilanSurface)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .aspectRatio(1f),
            contentAlignment = Alignment.Center,
        ) {
            val track = Color(0xFF23262B)
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 18.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    color = track,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                )
                if (soc != null) {
                    drawArc(
                        color = if (status.isCharging) Color(0xFF42D392) else MilanPrimary,
                        startAngle = 135f,
                        sweepAngle = (270f * (soc.coerceIn(0.0, 100.0) / 100.0)).toFloat(),
                        useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    soc?.let { "${it.toInt()}%" } ?: "--",
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    status.rangeKm?.let { "续航 ${it.toInt()} km" } ?: "续航 --",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF8A8F98),
                )
            }
        }
        if (status.isCharging) {
            Spacer(Modifier.height(12.dp))
            Text(
                status.chargeRemainMinutes?.let { "充电中 · 约 ${it.toInt()} 分钟充满" } ?: "充电中",
                color = Color(0xFF42D392),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** 常用控车入口；点击后要求输入操作密码。 */
@Composable
private fun ControlPanel(
    controlling: Boolean,
    onSelect: (ControlCommand) -> Unit,
) {
    val labels = listOf(
        "上锁", "解锁", "鸣笛寻车",
        "开空调", "关空调", "车窗全关",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MilanSurface)
            .padding(16.dp),
    ) {
        Text(
            if (controlling) "指令下发中…" else "远程控制",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF8A8F98),
        )
        Spacer(Modifier.height(12.dp))
        labels.chunked(3).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { label ->
                    val command = ControlCommands.byLabel(label)
                    Button(
                        onClick = { command?.let(onSelect) },
                        enabled = command != null && !controlling,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1E2126),
                            contentColor = Color(0xFFEDEFF2),
                        ),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
                    ) {
                        Text(label, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun OpPasswordDialog(
    command: ControlCommand,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(command.label) },
        text = {
            Column {
                Text(
                    "该指令会真实作用于车辆，请确认已在车旁或允许车辆自行动作。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF8A8F98),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("操作密码") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(password) },
                enabled = password.isNotBlank(),
            ) { Text("确认执行") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun StatusGrid(status: VehicleStatus) {
    val rows = listOf(
        "门锁" to when (status.locked) {
            true -> "已上锁"
            false -> "未上锁"
            null -> "--"
        },
        "档位" to (status.gear ?: "--"),
        "总里程" to (status.odometerKm?.let { "${it.toInt()} km" } ?: "--"),
        "车内温度" to (status.insideTempC?.let { "${it.toInt()}°C" } ?: "--"),
        "车速" to (status.speedKmh?.let { "${it.toInt()} km/h" } ?: "--"),
        "胎压" to tyreText(status),
        "位置" to (if (status.latitude != null && status.longitude != null) {
            String.format(Locale.US, "%.5f, %.5f", status.latitude, status.longitude)
        } else "--"),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MilanSurface),
    ) {
        rows.forEachIndexed { index, (label, value) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label, color = Color(0xFF8A8F98), style = MaterialTheme.typography.bodyMedium)
                Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
            if (index != rows.lastIndex) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(1.dp)
                        .background(Color(0xFF1E2126)),
                )
            }
        }
    }
}

private fun tyreText(status: VehicleStatus): String {
    val pressures = status.tyrePressures.map { StatusMapper.normalisePressure(it) }
    if (pressures.all { it == null }) return "--"
    return pressures.joinToString(" / ") { it?.let { p -> String.format(Locale.US, "%.1f", p) } ?: "--" } + " bar"
}

@Composable
private fun SignalDebug(status: VehicleStatus) {
    if (status.signals.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF141619))
            .padding(16.dp),
    ) {
        Text("原始信号 ${status.signals.size} 项", style = MaterialTheme.typography.bodySmall, color = Color(0xFF6C727C))
        Spacer(Modifier.height(6.dp))
        Text(
            status.signals.entries.joinToString("\n") { "${it.key} = ${it.value}" },
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF6C727C),
        )
    }
}

private suspend fun awaitNever() {
    kotlinx.coroutines.awaitCancellation()
}
