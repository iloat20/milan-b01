package com.milan.b01.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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

private val Muted = Color(0xFF8A8F98)
private val Dim = Color(0xFF6C727C)
private val TileBg = Color(0xFF1A1D21)
private val Divider = Color(0xFF1E2126)
private val ChargingGreen = Color(0xFF42D392)

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.start()
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            viewModel.stop()
        }
    }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = viewModel::refresh,
        modifier = modifier.fillMaxSize(),
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Header(
            title = state.vehicle?.nickname?.ifBlank { DEFAULT_TITLE } ?: DEFAULT_TITLE,
            vin = state.vehicle?.vin,
            refreshing = state.refreshing,
            onRefresh = viewModel::refresh,
        )

        Spacer(Modifier.height(18.dp))

        state.controlMessage?.let { message ->
            LaunchedEffect(message) {
                kotlinx.coroutines.delay(4_000)
                viewModel.dismissControlMessage()
            }
            MessageBanner(message)
            Spacer(Modifier.height(12.dp))
        }

        state.status?.let { status ->
            StaleHint(state.updatedAtMs)
            BatteryHero(status)
            val panels = openPanels(status)
            if (panels.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                PanelRow(panels)
            }
            Spacer(Modifier.height(14.dp))
            QuickLockRow(
                locked = status.locked,
                running = state.runningCommand,
                onControl = viewModel::control,
            )
            Spacer(Modifier.height(14.dp))
            ControlSection("空调", ControlCommands.Groups.AC, state.runningCommand, viewModel::control)
            Spacer(Modifier.height(14.dp))
            ControlSection("车身", ControlCommands.Groups.BODY, state.runningCommand, viewModel::control)
            Spacer(Modifier.height(14.dp))
            ControlSection("充电", ControlCommands.Groups.CHARGE, state.runningCommand, viewModel::control)
            Spacer(Modifier.height(14.dp))
            StatusGrid(status)
            Spacer(Modifier.height(14.dp))
            SignalDebug(status)
        }

        if (state.loading && state.status == null) {
            SkeletonHome()
        }

        state.error?.let {
            Spacer(Modifier.height(14.dp))
            OfflineCard(it, onRetry = viewModel::refresh, retrying = state.refreshing)
        }

        if (state.updatedAtMs > 0) {
            Spacer(Modifier.height(16.dp))
            Text(
                "更新于 " + SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(state.updatedAtMs)),
                style = MaterialTheme.typography.bodySmall,
                color = Dim,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
    }
}


/** 数据超过 5 分钟未更新时的提醒（后台刷新可能被系统推迟）。 */
@Composable
private fun StaleHint(updatedAtMs: Long) {
    if (updatedAtMs <= 0) return
    val ageMs = System.currentTimeMillis() - updatedAtMs
    if (ageMs < STALE_AFTER_MS) return
    val text = when {
        ageMs >= 60 * 60_000L -> "数据已超过 1 小时未更新"
        else -> "数据已超过 5 分钟未更新"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF22200F))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = Color(0xFFE8C56A))
    }
    Spacer(Modifier.height(10.dp))
}

/** 首屏骨架屏：保持特斯拉式形制，避免一片加载转圈。 */
@Composable
private fun SkeletonHome() {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "alpha",
    )
    Column {
        SkeletonBlock(height = 190.dp, alpha = alpha)
        Spacer(Modifier.height(14.dp))
        Row {
            SkeletonBlock(height = 56.dp, alpha = alpha, modifier = Modifier.weight(1f))
            Spacer(Modifier.size(12.dp))
            SkeletonBlock(height = 56.dp, alpha = alpha, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        SkeletonBlock(height = 132.dp, alpha = alpha)
        Spacer(Modifier.height(14.dp))
        SkeletonBlock(height = 132.dp, alpha = alpha)
    }
}

@Composable
private fun SkeletonBlock(height: androidx.compose.ui.unit.Dp, alpha: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(22.dp))
            .background(MilanSurface.copy(alpha = alpha)),
    )
}

/** 断网/接口失败时的兜底卡片。 */
@Composable
private fun OfflineCard(message: String, onRetry: () -> Unit, retrying: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF221418))
            .padding(18.dp),
    ) {
        Text("暂时无法连接车辆", style = MaterialTheme.typography.titleSmall, color = Color(0xFFFF9AA2))
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD79AA2))
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onRetry, enabled = !retrying) {
            Text(if (retrying) "重试中…" else "重试")
        }
    }
}

@Composable
private fun Header(
    title: String,
    vin: String?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                vin?.takeLast(6)?.let { "VIN …$it" } ?: "正在读取车辆",
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        TextButton(onClick = onRefresh, enabled = !refreshing) {
            Text(if (refreshing) "刷新中" else "刷新")
        }
    }
}

@Composable
private fun MessageBanner(message: String) {
    val failed = message.contains("失败") || message.contains("错误") || message.contains("密码")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (failed) Color(0xFF2A1518) else Color(0xFF12241C))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = if (failed) Color(0xFFFF9AA2) else Color(0xFF7BE3AE),
        )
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
            .padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.5f)
                .aspectRatio(1f),
            contentAlignment = Alignment.Center,
        ) {
            val track = Color(0xFF23262B)
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 16.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    color = track,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                if (soc != null) {
                    drawArc(
                        color = if (status.isCharging) ChargingGreen else MilanPrimary,
                        startAngle = 135f,
                        sweepAngle = (270f * (soc.coerceIn(0.0, 100.0) / 100.0)).toFloat(),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    soc?.let { "${it.toInt()}%" } ?: "--",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                )
                Text(
                    status.rangeKm?.let { "续航 ${it.toInt()} km" } ?: "续航 --",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when {
                status.isCharging && status.chargeRemainMinutes != null ->
                    "充电中 · ${remainText(status.chargeRemainMinutes!!)}充满（预计 ${etaText(status.chargeRemainMinutes!!)}）"
                status.isCharging -> "充电中"
                else -> "未在充电"
            },
            color = if (status.isCharging) ChargingGreen else Dim,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            MiniStat("总里程", status.odometerKm?.let { "${it.toInt()} km" } ?: "--")
            MiniStat("车内温度", status.insideTempC?.let { "${it.toInt()}°C" } ?: "--")
            MiniStat("档位", gearText(status.gear))
        }
    }
}

/** 剩余时间人类可读化：超过 60 分钟按小时 + 分钟展示。 */
private fun remainText(minutes: Double): String {
    val total = minutes.toInt().coerceAtLeast(0)
    if (total < 60) return "约 $total 分钟"
    val hours = total / 60
    val rest = total % 60
    return if (rest == 0) "约 $hours 小时" else "约 $hours 小时 $rest 分钟"
}

/** 预计充满的时刻。 */
private fun etaText(minutes: Double): String {
    val at = System.currentTimeMillis() + (minutes * 60_000L).toLong()
    return java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(at))
}

/** 从原始信号里挑出"未关好"的部件，避免拿错误的值做猜测。 */
private fun openPanels(status: VehicleStatus): List<String> {
    val signals = status.signals
    fun isOpen(vararg keys: String): Boolean = keys.any { signals[it] == "1" || signals[it] == "true" }
    return buildList {
        if (isOpen("lbcmDriverDoorStatus", "rbcmDriverDoorStatus", "lbcmLeftRearDoorStatus", "rbcmRightRearDoorStatus")) {
            add("车门未关")
        }
        if (isOpen("bbcmBackDoorStatus")) add("后备箱未关")
        if (isOpen("hoodStatus")) add("前舱未关")
        if (isOpen("driverWindowStatus", "rightFrontWindowStatus", "leftRearWindowStatus", "rightRearWindowStatus")) {
            add("车窗未关")
        }
    }
}

@Composable
private fun PanelRow(panels: List<String>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        panels.forEach { label ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF22200F))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFFE8C56A))
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = Dim)
    }
}

/**
 * 门锁只保留一个开关式按钮：已上锁点击即解锁，未上锁点击即上锁。
 * 右侧留一个寻车按钮，其余指令在下方分组里。
 */
@Composable
private fun QuickLockRow(
    locked: Boolean?,
    running: String?,
    onControl: (ControlCommand) -> Unit,
) {
    val lockCommand = ControlCommands.byLabel("上锁")
    val unlockCommand = ControlCommands.byLabel("解锁")
    val findCommand = ControlCommands.byLabel("鸣笛寻车")
    val isLocked = locked == true
    val next = if (isLocked) unlockCommand else lockCommand

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigAction(
            label = if (isLocked) "解锁" else "上锁",
            hint = when (locked) {
                true -> "当前已上锁"
                false -> "当前未上锁"
                null -> "锁定车辆"
            },
            emphasized = isLocked,
            enabled = next != null && running == null,
            busy = next != null && running == next.label,
            modifier = Modifier.weight(2f),
            onClick = { next?.let(onControl) },
        )
        BigAction(
            label = "寻车",
            hint = "鸣笛闪灯",
            emphasized = false,
            enabled = findCommand != null && running == null,
            busy = running == "鸣笛寻车",
            modifier = Modifier.weight(1f),
            onClick = { findCommand?.let(onControl) },
        )
    }
}

@Composable
private fun BigAction(
    label: String,
    hint: String,
    emphasized: Boolean,
    enabled: Boolean,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (emphasized) MilanPrimary.copy(alpha = 0.16f) else TileBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Text(
            if (busy) "下发中…" else label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (emphasized) MilanPrimary else Color(0xFFEDEFF2),
        )
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = Dim)
    }
}

@Composable
private fun ControlSection(
    title: String,
    commands: List<ControlCommand>,
    running: String?,
    onControl: (ControlCommand) -> Unit,
) {
    if (commands.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MilanSurface)
            .padding(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodySmall, color = Muted)
        Spacer(Modifier.height(10.dp))
        commands.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { command ->
                    TileAction(
                        label = command.label,
                        busy = running == command.label,
                        enabled = running == null,
                        modifier = Modifier.weight(1f),
                        onClick = { onControl(command) },
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun TileAction(
    label: String,
    busy: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(TileBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (busy) "下发中…" else label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) Color(0xFFEDEFF2) else Dim,
        )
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
        "档位" to gearText(status.gear),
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
                Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium)
                Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
        )
            }
            if (index != rows.lastIndex) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(1.dp)
                        .background(Divider),
                )
            }
        }
    }
}

@Composable
private fun SignalDebug(status: VehicleStatus) {
    if (status.signals.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF141619))
            .clickable { expanded = !expanded }
            .padding(16.dp),
    ) {
        Text(
            "原始信号 ${status.signals.size} 项 · ${if (expanded) "点击收起" else "点击展开"}",
            style = MaterialTheme.typography.bodySmall,
            color = Dim,
        )
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Text(
                status.signals.entries.joinToString("\n") { "${it.key} = ${it.value}" },
                style = MaterialTheme.typography.bodySmall,
                color = Dim,
            )
        }
    }
}

private fun gearText(gear: String?): String = when (gear?.trim()?.uppercase()) {
    null, "" -> "--"
    "0", "P", "PARK", "驻车" -> "P 挡"
    "1", "R" -> "R 挡"
    "2", "N" -> "N 挡"
    "3", "D" -> "D 挡"
    else -> gear
}

private fun tyreText(status: VehicleStatus): String {
    val pressures = status.tyrePressures.map { StatusMapper.normalisePressure(it) }
    if (pressures.all { it == null }) return "--"
    return pressures.joinToString(" / ") { it?.let { p -> String.format(Locale.US, "%.1f", p) } ?: "--" } + " bar"
}

private const val DEFAULT_TITLE = "我的 B01"

/** 车况超过这个时长未更新就给出过期提示。 */
private const val STALE_AFTER_MS = 5 * 60_000L
