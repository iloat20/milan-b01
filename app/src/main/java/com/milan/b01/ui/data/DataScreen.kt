package com.milan.b01.ui.data

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milan.b01.data.ChargeSession
import android.content.Intent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.HistoryExporter
import kotlinx.coroutines.launch
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.EnergySlice
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Accent = MilanPrimary
private val Muted = Color(0xFF8A8F98)
private val Faint = Color(0xFF6C727C)
private val SliceColors = listOf(
    Color(0xFF4C8DFF),
    Color(0xFF42D392),
    Color(0xFF8A8F98),
    Color(0xFFFFB020),
)

/**
 * 数据页：能耗与里程报表。
 *
 * 布局参照特斯拉 App：一个大数字做视觉锚点，下面是趋势与构成，不做仪表盘堆砌。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DataScreen(
    modifier: Modifier = Modifier,
    viewModel: DataViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.start() }
    val report = state.report

    PullToRefreshBox(
        isRefreshing = state.loading,
        onRefresh = viewModel::refresh,
        modifier = modifier.fillMaxSize(),
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 24.dp, bottom = 28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("能耗", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "用车与能耗统计",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }
            TextButton(onClick = viewModel::refresh, enabled = !state.loading) {
                Text(if (state.loading) "刷新中…" else "刷新", color = Accent)
            }
        }

        if (state.sessions.isNotEmpty() || state.report != null) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RangeChip("7 天", selected = state.rangeDays == 7) { viewModel.setRange(7) }
                Spacer(Modifier.size(8.dp))
                RangeChip("30 天", selected = state.rangeDays == 30) { viewModel.setRange(30) }
                Spacer(Modifier.weight(1f))
                ExportButton(vin = state.vin)
            }
        }

        Spacer(Modifier.height(18.dp))

        if (state.mileageTrend.isNotEmpty()) {
            SectionCard(title = "每日里程", subtitle = "近 ${state.mileageTrend.size} 天（本地采样）") {
                TrendChart(state.mileageTrend, unit = "km")
            }
            Spacer(Modifier.height(14.dp))
        }

        if (state.socCurve.size > 1) {
            SectionCard(title = "电量曲线", subtitle = "近 ${state.rangeDays} 天（本地采样）") {
                SocCurve(state.socCurve)
            }
            Spacer(Modifier.height(14.dp))
        }

        // 本地充电记录先渲染，即便能耗接口失败也能看到历史。
        if (state.rangeSessions.isNotEmpty()) {
            ChargeSection(state)
            Spacer(Modifier.height(14.dp))
        }

        when {
            state.loading && report == null -> LoadingBlock()
            report != null && !report.isEmpty -> ReportContent(report, state)
            state.error != null -> ErrorBlock(state.error.orEmpty(), viewModel::refresh)
            else -> EmptyBlock()
        }

        // 远端能耗失败但本地有数据时，只在末尾提示，不遮挡本地统计。
        if (state.error != null && report != null && !report.isEmpty) {
            Spacer(Modifier.height(12.dp))
            Text(
                "远端能耗数据加载失败：${state.error}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFE8C56A),
            )
        }
    }
    }
}


@Composable
private fun RangeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent.copy(alpha = 0.18f) else Color(0xFF1A1D21))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Accent else Muted,
        )
    }
}

/** 导出本地采样为 CSV 并走系统分享。 */
@Composable
private fun ExportButton(vin: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    TextButton(
        enabled = !working && vin.isNotBlank(),
        onClick = {
            working = true
            scope.launch {
                runCatching {
                    val intent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val file = HistoryExporter.exportCsv(context, vin)
                        HistoryExporter.shareIntent(context, file)
                    }
                    context.startActivity(Intent.createChooser(intent, "导出车况记录"))
                }
                working = false
            }
        },
    ) {
        Text(if (working) "导出中…" else "导出 CSV", color = Muted)
    }
}

@Composable
private fun ChargeSection(state: DataUiState) {
    val week = state.rangeSessions
    SectionCard(
        title = "充电记录",
        subtitle = if (week.isEmpty()) null else "近 ${state.rangeDays} 天 ${week.size} 次",
    ) {
        if (week.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                HeroStat(
                    label = "充电总量",
                    value = "${formatNumber(week.sumOf { it.energyKwh })} kWh",
                    modifier = Modifier.weight(1f),
                )
                HeroStat(
                    label = "估算电费",
                    value = "¥${formatMoney(week.sumOf { it.energyKwh } * state.electricityPrice)}",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(14.dp))
        }
        val recent = state.sessions.take(6)
        recent.forEachIndexed { index, session ->
            if (index > 0) Divider()
            ChargeRow(session)
        }
        if (state.sessions.size > recent.size) {
            Spacer(Modifier.height(10.dp))
            Text(
                "仅显示最近 ${recent.size} 次，共 ${state.sessions.size} 次",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
    }
}

@Composable
private fun ChargeRow(session: ChargeSession) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "${formatNumber(session.startSoc, 0)}% → ${formatNumber(session.endSoc, 0)}%",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${dayText(session.startMs)} · ${durationText(session.durationMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
        Text(
            "${formatNumber(session.energyKwh)} kWh",
            style = MaterialTheme.typography.bodyMedium,
            color = Accent,
        )
    }
}

@Composable
private fun Divider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(0xFF23262B)),
    )
}

private fun dayText(ms: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(ms))

private fun durationText(ms: Long): String {
    val minutes = (ms / 60_000L).toInt()
    if (minutes < 60) return "${minutes} 分钟"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) "${hours} 小时" else "${hours} 小时 ${rest} 分"
}

private fun formatMoney(value: Double): String = String.format(Locale.CHINA, "%.1f", value)

@Composable
private fun ReportContent(report: EnergyReport, state: DataUiState) {
    EnergyHero(report)
    if (report.weekTrend.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        SectionCard(title = "能耗趋势", subtitle = "近 ${report.weekTrend.size} 个周期") {
            TrendChart(report.weekTrend, unit = if (report.weekTrend.any { it.value > 40 }) "km" else "kWh")
        }
    }
    if (report.composition.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        SectionCard(title = "能耗构成", subtitle = "近 7 天") {
            CompositionBars(report.composition)
        }
    }
    Spacer(Modifier.height(14.dp))
    SectionCard(title = "车辆累计", subtitle = null) {
        FactRow("总里程", formatKm(report.totalMileageKm))
        if (report.recentMileageKm != null) FactRow("近 7 天行驶", formatKm(report.recentMileageKm))
        FactRow("累计能耗", report.cumulativeEnergyKwh?.let { "${formatNumber(it)} kWh" } ?: "—")
        if (report.rankLabel != null) FactRow("能耗排名", report.rankLabel)
        state.localMileageKm?.let { FactRow("本地记录里程（近 ${state.rangeDays} 天）", formatKm(it)) }
        state.localEfficiency?.let { FactRow("本地估算电耗", "${formatNumber(it)} kWh/100km") }
    }
    if (report.rawFields.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        RawFields(report)
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "更新于 ${timeText(report.capturedAtMs)}",
        style = MaterialTheme.typography.labelSmall,
        color = Faint,
    )
}

@Composable
private fun EnergyHero(report: EnergyReport) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MilanSurface)
            .padding(22.dp),
    ) {
        Text("平均能耗", style = MaterialTheme.typography.labelMedium, color = Muted)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                report.averageConsumption?.let { formatNumber(it) } ?: "—",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = Color.White,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                "kWh/100km",
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                label = "近 7 天行驶",
                value = formatKm(report.recentMileageKm),
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "累计能耗",
                value = report.cumulativeEnergyKwh?.let { "${formatNumber(it)} kWh" } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Faint)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MilanSurface)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) {
                Spacer(Modifier.weight(1f))
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Faint)
            }
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

/** 电量随时间的折线：面积渐变填充 + 两点标签，特斯拉式的主色曲线。 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SocCurve(points: List<EnergyPoint>) {
    val lowest = remember(points) { points.minOf { it.value } }
    val highest = remember(points) { points.maxOf { it.value }.coerceAtLeast(lowest + 1.0) }
    val accent = Color(0xFF4C8DFF)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
    ) {
        val count = points.size
        val stepX = if (count > 1) size.width / (count - 1) else size.width
        val top = 8f
        val bottom = size.height - 8f
        fun yOf(value: Double): Float =
            bottom - ((value - lowest) / (highest - lowest)).toFloat() * (bottom - top)

        val line = Path()
        points.forEachIndexed { index, point ->
            val x = index * stepX
            val y = yOf(point.value)
            if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo((count - 1) * stepX, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(
            path = area,
            brush = Brush.verticalGradient(
                colors = listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.02f)),
                startY = top,
                endY = size.height,
            ),
        )
        drawPath(
            path = line,
            color = accent,
            style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
    Spacer(Modifier.height(6.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            points.first().label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF6C727C),
        )
        Text(
            "${lowest.toInt()}% → ${highest.toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF8A8F98),
        )
        Text(
            points.last().label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF6C727C),
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.TrendChart(points: List<EnergyPoint>, unit: String) {
    val max = remember(points) { points.maxOfOrNull { it.value }?.takeIf { it > 0 } ?: 1.0 }
    val barColor = Color(0xFF242830)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp),
    ) {
        val count = points.size.coerceAtLeast(1)
        val slot = size.width / count
        val barWidth = (slot * 0.46f).coerceAtLeast(6f)
        val baseline = size.height - 2f
        points.forEachIndexed { index, point ->
            val ratio = (point.value / max).toFloat().coerceIn(0.02f, 1f)
            val barHeight = ratio * (size.height - 12f)
            val left = slot * index + (slot - barWidth) / 2f
            drawRoundRect(
                color = if (index == points.lastIndex) Accent else barColor,
                topLeft = Offset(left, baseline - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(modifier = Modifier.fillMaxWidth()) {
        points.forEach { point ->
            Text(
                point.label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
                fontSize = 10.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "最高 ${formatNumber(max)} $unit",
        style = MaterialTheme.typography.labelSmall,
        color = Faint,
    )
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.CompositionBars(slices: List<EnergySlice>) {
    val total = slices.sumOf { it.value }.takeIf { it > 0 } ?: 1.0
    slices.forEachIndexed { index, slice ->
        val fraction = (slice.value / total).toFloat().coerceIn(0f, 1f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                slice.label,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFD5D8DE),
                modifier = Modifier.weight(1f),
            )
            Text(
                "${(fraction * 100).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
            Spacer(Modifier.size(10.dp))
            Text(
                "${formatNumber(slice.value)} kWh",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFD5D8DE),
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF1F2329)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SliceColors[index % SliceColors.size]),
            )
        }
        if (index != slices.lastIndex) Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.FactRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Muted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RawFields(report: EnergyReport) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF121417))
            .clickable { expanded = !expanded }
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "原始字段 ${report.rawFields.size} 项",
                style = MaterialTheme.typography.labelMedium,
                color = Faint,
                modifier = Modifier.weight(1f),
            )
            Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelSmall, color = Accent)
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            report.rawFields.forEach { (key, value) ->
                Text(
                    "$key = $value",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF9AA0A8),
                )
            }
        }
    }
}

@Composable
private fun LoadingBlock() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF2A1518))
            .padding(18.dp),
    ) {
        Text("加载失败", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Color(0xFFFF9AA2))
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE0A7AC))
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onRetry) { Text("重试", color = Accent) }
    }
}

@Composable
private fun EmptyBlock() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MilanSurface)
            .padding(20.dp),
    ) {
        Text("暂无能耗数据", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            "车辆上报能耗后这里会出现平均能耗、趋势与构成。可以先下拉刷新试试。",
            style = MaterialTheme.typography.bodySmall,
            color = Faint,
        )
    }
}

private fun formatNumber(value: Double, digits: Int? = null): String {
    if (!value.isFinite()) return "—"
    if (digits != null) return String.format(Locale.US, "%.${digits}f", value)
    return if (value >= 100 || value == value.toLong().toDouble()) {
        String.format(Locale.US, "%.0f", value)
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

private fun formatKm(value: Double?): String =
    if (value == null || !value.isFinite()) "—" else "${formatNumber(value)} km"

private fun timeText(ms: Long): String =
    if (ms <= 0) "—" else SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(ms))
