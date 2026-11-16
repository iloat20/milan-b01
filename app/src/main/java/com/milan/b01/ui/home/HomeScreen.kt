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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
