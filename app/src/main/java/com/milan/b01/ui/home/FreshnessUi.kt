package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanWarning
import kotlinx.coroutines.delay
import com.milan.b01.ui.theme.MilanWarningContainer
import com.milan.b01.ui.theme.MilanWarningText

/**
 * 每秒/每十秒自走的时间。
 *
 * 只在它自己的 Composable 里读取：如果把它提到 HomeScreen 顶层，整页会每秒重组一次，
 * 30 秒轮询省下来的那点开销会在这里被吃回去。
 */
@Composable
private fun rememberTickingNow(capturedAtMs: Long): Long {
    val now by produceState(initialValue = System.currentTimeMillis(), capturedAtMs) {
        while (true) {
            val current = System.currentTimeMillis()
            value = current
            val age = current - capturedAtMs
            delay(if (age in 0 until 60_000L) 1_000L else 10_000L)
        }
    }
    return now
}

private fun dotColor(level: FreshnessLevel): Color = when (level) {
    FreshnessLevel.FRESH -> MilanSuccess
    FreshnessLevel.STALE -> MilanWarning
    FreshnessLevel.SLEEPING, FreshnessLevel.UNKNOWN -> MilanTertiary
}

/** 顶栏副标题里的"● 12 秒前"：圆点表达新鲜度，文字说清多久。 */
@Composable
internal fun FreshnessIndicator(
    capturedAtMs: Long,
    pollSeconds: Int,
    modifier: Modifier = Modifier,
) {
    val now = rememberTickingNow(capturedAtMs)
    val freshness = FreshnessRules.of(capturedAtMs, now, pollSeconds)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(dotColor(freshness.level)),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            freshness.text,
            style = MaterialTheme.typography.labelSmall,
            color = if (freshness.level == FreshnessLevel.STALE) MilanSecondary else MilanTertiary,
            maxLines = 1,
        )
    }
}

/**
 * 数据滞后时的细提示条。
 *
 * 只提示、不禁用控车：车况旧不等于车辆离线，发一条上锁指令本身会唤醒车辆。
 * 把"数据旧"当成"车离线"会把唯一能自救的操作关掉。
 */
@Composable
internal fun FreshnessNotice(
    capturedAtMs: Long,
    pollSeconds: Int,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberTickingNow(capturedAtMs)
    val freshness = FreshnessRules.of(capturedAtMs, now, pollSeconds)
    if (freshness.level != FreshnessLevel.STALE && freshness.level != FreshnessLevel.SLEEPING) return

    val tail = if (freshness.level == FreshnessLevel.STALE) {
        "，车辆可能处于休眠，点按刷新"
    } else {
        "，点按刷新尝试唤醒车辆"
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(MilanWarningContainer)
            .clickable(onClick = onRefresh)
            .semantics { role = Role.Button }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MilanIcon(MilanIconKind.Clock, size = 14.dp, tint = MilanWarning, strokeWidth = 1.6.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            "车况${freshness.text}$tail",
            style = MaterialTheme.typography.labelSmall,
            color = MilanWarningText,
            modifier = Modifier.weight(1f),
        )
    }
}
