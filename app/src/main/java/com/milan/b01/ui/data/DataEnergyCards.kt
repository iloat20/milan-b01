package com.milan.b01.ui.data

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.milan.b01.data.ControlEventSummary
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.EnergySlice
import com.milan.b01.data.SinceCharge
import com.milan.b01.ui.theme.MilanWarning
import kotlin.math.roundToInt
import com.milan.b01.ui.theme.MilanSurfaceSubtle
import com.milan.b01.ui.theme.MilanTextSoft

/**
 * 数据页的事件与构成卡：自上次充电、远程温控/哨兵、能耗构成。
 *
 * 趋势图留在 `DataTrendSections.kt`；这里单独承载“发生过什么”和“电耗怎么构成”。
 */
/**
 * 自上次充电以来的本地采样摘要。
 *
 * 只摆里程表增量与 SOC 变化；本周期电量、电耗、行驶/停车拆分都需要充电枪计量或
 * 逐项能耗字段，本地没有，服务端也没有，不能靠 SOC × 电池容量补出来。
 */
@Composable
internal fun SinceChargeCard(since: SinceCharge, nowMs: Long) {
    SectionCard(
        title = "自上次充电",
        subtitle = buildString {
            append(relativeTime(since.chargedAtMs, nowMs))
            if (since.chargingNow) append(" · 正在充电")
        },
    ) {
        FactRow(
            "里程增量",
            since.distanceKm?.let { "${formatNumber(it)} km" } ?: "—",
        )
        FactRow(
            "SOC",
            "${formatNumber(since.socFrom, 0)}% → ${formatNumber(since.socTo, 0)}%",
        )
        FactRow("采样时间", relativeTime(since.sampledAtMs, nowMs))
        Spacer(Modifier.height(8.dp))
        Text(
            "本周期电量与电耗未做估算：服务端没有该周期电量，本地只有 SOC 与里程采样。",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )
    }
}

/**
 * 远程温控 / 哨兵操作记录：只回答"发生过几次、确认了几次"，不把次数折算成 kWh。
 *
 * 车端没有提供每次远程操作的耗电量，任何"预计消耗"都是编出来的数字。
 * 这里建立的是可追溯线索：用户看到某段时间能耗偏高时，能知道期间是否有远程温控。
 */
@Composable
internal fun ControlEventCard(summary: ControlEventSummary, windowDays: Int, nowMs: Long) {
    SectionCard(title = "远程温控与哨兵", subtitle = "近 $windowDays 天") {
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                label = "远程温控 · 操作次数",
                value = "${summary.climateTotal} 次",
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "哨兵 · 操作次数",
                value = "${summary.sentryTotal} 次",
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "已确认 ${summary.confirmedTotal} · 未确认 ${summary.unconfirmedTotal}",
            style = MaterialTheme.typography.labelSmall,
            color = if (summary.unconfirmedTotal > 0) MilanWarning else Faint,
        )
        summary.lastAtMs?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                "最近一次 ${dayText(it)} · ${relativeTime(it, nowMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
    }
}

/**
 * 上周能耗构成：先给"驱动"与"整车"两个层级，再给三段拆分。
 *
 * 不把"整车 = 驱动 + 其它"藏在三根条里让用户自己加；也不在缺附件字段时
 * 把驱动电耗冒充成整车电耗。
 */
@Composable
internal fun EnergyBreakdownCard(report: EnergyReport) {
    val breakdown = report.breakdown
    SectionCard(title = "上周能耗构成", subtitle = "车端 · kWh") {
        Row(modifier = Modifier.fillMaxWidth()) {
            HeroStat(
                label = "驱动电耗",
                value = report.driveEnergyKwh?.let { "${formatNumber(it)} kWh" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            HeroStat(
                label = "整车电耗（含附件）",
                value = report.wholeVehicleEnergyKwh?.let { "${formatNumber(it)} kWh" } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        val accessoryShare = report.accessoryEnergyKwh?.let { accessory ->
            report.wholeVehicleEnergyKwh?.takeIf { it > 0.0 }?.let { whole ->
                (accessory / whole * 100.0).roundToInt().coerceIn(0, 100)
            }
        }
        if (accessoryShare != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "附件（空调+其他）占整车 $accessoryShare%",
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (breakdown.hasAccessoryBreakdown) {
            CompositionBars(report.composition)
        } else {
            Text(
                "仅驱动电耗",
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarning,
            )
        }
        if (breakdown.driveKwh == null && breakdown.hasAccessoryBreakdown) {
            Spacer(Modifier.height(6.dp))
            Text(
                "缺少驱动电耗",
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarning,
            )
        } else if (report.wholeVehicleEnergyKwh == null && breakdown.hasAccessoryBreakdown) {
            Spacer(Modifier.height(6.dp))
            Text(
                "无法计算整车",
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarning,
            )
        }
    }
}

@Composable
internal fun ColumnScope.CompositionBars(slices: List<EnergySlice>) {
    val total = slices.sumOf { it.value }.takeIf { it > 0 } ?: 1.0
    slices.forEachIndexed { index, slice ->
        val fraction = (slice.value / total).toFloat().coerceIn(0f, 1f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                slice.label,
                style = MaterialTheme.typography.bodySmall,
                color = MilanTextSoft,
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
                color = MilanTextSoft,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MilanSurfaceSubtle),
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
