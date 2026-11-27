package com.milan.b01.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.SeatClimate
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.protocol.SeatKind
import com.milan.b01.protocol.SeatPosition
import com.milan.b01.ui.components.ControlTile
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanWarning
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanWarningText
import com.milan.b01.ui.theme.MilanTextSize

/**
 * 首页基础卡片（状态 Hero、徽章、空调、原始信号）。
 *
 * 车身与充电已经拆到 [BodyCards.kt]/[ChargeCard.kt] 的"状态卡 + 控制卡"；
 * 快捷动作在 `QuickControls.kt`，车辆数据在 `DriveCards.kt`；
 * 这里只保留页面骨架直接依赖的基础模块，避免 HomeCards 继续膨胀。
 */
@Composable
internal fun StatusHero(status: VehicleStatus, pendingVerification: Boolean = false) {
    val soc = status.soc
    val target = ((soc ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
    // 只把 State 交给绘制阶段读取：动画每帧只触发重绘，不再重组整张状态卡。
    val fraction = animateFloatAsState(
        targetValue = target,
        animationSpec = tween(600),
        label = "soc",
    )
    val minFraction = if (soc != null) 0.02f else 0f
    MilanCard(padding = HomeDensity.card) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        soc?.let { "${it.toInt()}" } ?: "--",
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = MilanTextSize.Display),
                        color = MilanText,
                    )
                    Text(
                        "%",
                        style = MaterialTheme.typography.titleSmall,
                        color = MilanSecondary,
                        modifier = Modifier.padding(bottom = 5.dp, start = 2.dp),
                    )
                }
                Text("电量", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        status.rangeKm?.let { "${it.toInt()}" } ?: "--",
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = MilanTextSize.MetricLarge),
                        color = MilanText,
                    )
                    Text(
                        "km",
                        style = MaterialTheme.typography.labelMedium,
                        color = MilanSecondary,
                        modifier = Modifier.padding(bottom = 4.dp, start = 2.dp),
                    )
                }
                Text("剩余续航", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
            }
        }

        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MilanText.copy(alpha = 0.12f))
                .drawBehind {
                    val width = (size.width * fraction.value.coerceAtLeast(minFraction))
                        .coerceIn(0f, size.width)
                    drawRoundRect(
                        color = MilanSuccess,
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                    )
                },
        )

        // 上一条指令还没等到车辆回报：这张卡上的门锁/电量仍是旧快照，必须明说。
        if (pendingVerification) {
            Spacer(Modifier.height(6.dp))
            Text(
                "上一条指令尚未收到车辆回报，当前状态可能滞后",
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarning,
            )
        }

        Spacer(Modifier.height(8.dp))
        // 2×2 而不是一行四格：320dp 屏上四格只剩 70dp，长文案必被截断。
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroBadge(
                icon = if (status.locked == false) MilanIconKind.Unlock else MilanIconKind.Lock,
                text = when (status.locked) {
                    true -> "已上锁"
                    false -> "未上锁"
                    null -> "锁止未知"
                },
                highlighted = status.locked == false,
                modifier = Modifier.weight(1f),
            )
            HeroBadge(
                icon = MilanIconKind.Bolt,
                text = status.chargeLabel,
                highlighted = status.isCharging,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroBadge(
                icon = MilanIconKind.Snowflake,
                text = acChipText(status),
                highlighted = false,
                modifier = Modifier.weight(1f),
            )
            HeroBadge(
                icon = MilanIconKind.Car,
                text = bodyChipText(status),
                highlighted = openPanels(status).isNotEmpty(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun HeroBadge(
    icon: MilanIconKind,
    text: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        // 与快捷动作、折叠行共用同一套实心 Tesla glyph：之前 12dp 线稿锁/风扇/闪电
        // 和 Canvas 车混在一张卡里，重量与轮廓都不一致。
        MilanCardIcon(
            icon,
            size = 13.dp,
            tint = if (highlighted) MilanWarning else MilanSecondary,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) MilanWarningText else MilanSecondary,
            maxLines = 1,
        )
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ClimateCard(
    status: VehicleStatus,
    running: String?,
    onControl: (ControlCommand) -> Unit,
) {
    val on = acOn(status)
    val setTemp = acTemp(status)
    val climate = remember(status.signals) { StatusMapper.climate(status.signals) }
    var showClimateDialog by remember { mutableStateOf(false) }
    var seatDialog by remember { mutableStateOf<SeatPosition?>(null) }
    val seatsEnabled = running == null && isParked(status)
    MilanCard(padding = HomeDensity.card) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        // 没上报设定温度时不能编一个 24°C：用户会据此以为空调真设在 24 度。
                        setTemp?.let { "${it.toInt()}" } ?: "--",
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = MilanTextSize.Value),
                        color = if (on == true) MilanText else MilanSecondary,
                    )
                    Text(
                        "°C",
                        style = MaterialTheme.typography.labelMedium,
                        color = MilanTertiary,
                        modifier = Modifier.padding(bottom = 4.dp, start = 2.dp),
                    )
                }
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
                    status.insideTempC?.let { "车内 ${it.toInt()}°C" } ?: "车内温度 --",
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
            }
        }
        Spacer(Modifier.height(8.dp))
        // 四个空调动作统一 2×2 等大：之前"开空调"整行通栏、极速三个挤三列，
        // 既大小不一，第四个按钮还会单独落单占一行。文案最长的「极速降温」决定列宽。
        // 状态未知时不要猜成“关着”：磁贴路径已经明确拒绝这种猜测，首页必须一致。
        val acCommand = when (on) {
            true -> ControlCommands.byLabel("关空调")
            false -> ControlCommands.byLabel("开空调")
            null -> null
        }
        val quickCommands = listOf("极速降温", "极速升温", "极速通风")
            .mapNotNull { ControlCommands.byLabel(it) }
        val tiles = buildList {
            acCommand?.let { add(it) }
            addAll(quickCommands)
        }
        // 四个动作并排一行：2×2 会把卡片撑高一张小卡，四枚紧凑瓦片仍有 48dp 触控高度。
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tiles.forEach { command ->
                val isToggle = command == acCommand
                ControlTile(
                    label = command.label,
                    busy = running == command.label,
                    enabled = running == null,
                    // 空调开着时"关空调"高亮，让当前状态在按钮本身上可见。
                    emphasized = if (isToggle) on == true else running == command.label,
                    compact = true,
                    modifier = Modifier.weight(1f),
                    onClick = { onControl(command) },
                )
            }
        }
        // 精确设定是 0.9.5 里最有价值的一条：MILAN 过去只能在 24°C 和极速三档之间二选一。
        TextButton(
            onClick = { showClimateDialog = true },
            enabled = running == null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "调节温度与风量",
                style = MaterialTheme.typography.labelMedium,
                color = if (running == null) MilanSecondary else MilanTertiary,
            )
            Spacer(Modifier.width(4.dp))
            MilanIcon(MilanIconKind.Chevron, size = 12.dp, tint = MilanTertiary)
        }
        if (climate.anySeatKnown) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("座椅", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
                Spacer(Modifier.weight(1f))
                if (!seatsEnabled) {
                    Text(
                        if (running != null) "控车中…" else "P 挡驻车后可调",
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanTertiary,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SeatPosition.entries.forEach { position ->
                    val seat = climate.seat(position) ?: return@forEach
                    if (!seat.isKnown) return@forEach
                    SeatChip(
                        position = position,
                        seat = seat,
                        enabled = seatsEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = { seatDialog = position },
                    )
                }
            }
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
    seatDialog?.let { position ->
        SeatControlDialog(
            position = position,
            seat = climate.seat(position),
            onDismiss = { seatDialog = null },
            onConfirm = { command ->
                seatDialog = null
                onControl(command)
            },
        )
    }
}

/** 座椅瓦片：只读展示档位；行驶中禁点，避免把座椅动作误发到行驶场景。 */
@Composable
private fun SeatChip(
    position: SeatPosition,
    seat: SeatClimate,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val active = (seat.heatLevel ?: 0) > 0 || (seat.ventLevel ?: 0) > 0
    val text = when {
        (seat.heatLevel ?: 0) > 0 -> "加热 ${seat.heatLevel}"
        (seat.ventLevel ?: 0) > 0 -> "通风 ${seat.ventLevel}"
        seat.heatLevel == 0 || seat.ventLevel == 0 -> "关"
        else -> "--"
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(MilanSurfaceHigh)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Text(position.label, style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
        Spacer(Modifier.height(2.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = when {
                !enabled -> MilanTertiary
                active -> MilanText
                else -> MilanSecondary
            },
        )
    }
}

/** 原始信号只做核对入口：不在这里重复解释，避免和上方卡片争夺视觉层级。 */
@Composable
internal fun RawSignals(status: VehicleStatus) {
    if (status.signals.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val dump = remember(status.signals) {
        status.signals.entries.joinToString("\n") { "${it.key} = ${it.value}" }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(MilanSurfaceHigh)
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "原始信号 ${status.signals.size} 项",
                style = MaterialTheme.typography.labelMedium,
                color = MilanTertiary,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Milan raw signals", dump))
                    Toast.makeText(context, "原始信号已复制", Toast.LENGTH_SHORT).show()
                },
            ) {
                Text("复制", style = MaterialTheme.typography.labelSmall, color = MilanSecondary)
            }
            MilanIcon(MilanIconKind.Chevron, size = 14.dp, tint = MilanTertiary)
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Text(
                dump,
                style = MaterialTheme.typography.labelSmall,
                color = MilanTertiary,
            )
        }
    }
}
