package com.milan.b01.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanMotion
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanWarning
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanWarningText
import com.milan.b01.ui.theme.MilanTextSize

/**
 * 首页基础卡片（状态 Hero、徽章、原始信号）。
 *
 * 车身与充电已经拆到 [BodyCards.kt]/[ChargeCard.kt] 的"状态卡 + 控制卡"；
 * 空调拆到 [ClimateCard.kt]，快捷动作在 `QuickControls.kt`，车辆数据在 `DriveCards.kt`；
 * 这里只保留页面骨架直接依赖的基础模块，避免 HomeCards 继续膨胀。
 */

@Composable
internal fun StatusHero(status: VehicleStatus, pendingVerification: Boolean = false) {
    val soc = status.soc
    val target = ((soc ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
    // 只把 State 交给绘制阶段读取：动画每帧只触发重绘，不再重组整张状态卡。
    val fraction = animateFloatAsState(
        targetValue = target,
        animationSpec = tween(MilanMotion.ValueMs),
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


/** 原始信号只做核对入口：不在这里重复解释，避免和上方卡片争夺视觉层级。 */
@Composable
internal fun RawSignals(status: VehicleStatus) {
    if (status.signals.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val dump = remember(status.signals, expanded) {
        // 折叠时只保留计数，不把几百条信号拼成一份一直挂在 Composition 里的字符串；
        // “复制”按钮需要时再按当前参数现拼。
        if (expanded) signalDump(status.signals) else ""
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
                    clipboard.setPrimaryClip(ClipData.newPlainText("Milan raw signals", signalDump(status.signals)))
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

private fun signalDump(signals: Map<String, String>): String =
    signals.entries.joinToString("\n") { "${it.key} = ${it.value}" }
