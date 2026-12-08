package com.milan.b01.ui.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.milan.b01.control.ControlTimelineEntry
import com.milan.b01.data.ControlTimelineBus
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.components.SectionHeader
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSpacing
import com.milan.b01.ui.theme.MilanTertiary

/**
 * DEBUG-only 控车指令时间线（计划 8.4）：列出 submit→claim→send→ack→effect→verify
 * 六阶段的相邻毫秒差，排查指令卡在发送还是卡在回执。
 *
 * release 包由页面用 `BuildConfig.DEBUG` 分支挡住，这一段不进界面；本文件不读时钟、不落盘。
 */

/** 单行格式化：`#12 上锁 120ms → 80ms → 300ms → — → —`；未到达的阶段记 “—”。 */
internal fun formatTimelineEntry(entry: ControlTimelineEntry): String {
    val steps = listOf(
        entry.submitAtMs to entry.claimAtMs,
        entry.claimAtMs to entry.sendAtMs,
        entry.sendAtMs to entry.ackAtMs,
        entry.ackAtMs to entry.effectAtMs,
        entry.effectAtMs to entry.verifyAtMs,
    ).map { (from, to) ->
        if (from > 0L && to > 0L) "${to - from}ms" else "—"
    }
    return "#${entry.pendingId} ${entry.label} ${steps.joinToString(" → ")}"
}

/** 时间线列表卡片；调用方必须包在 `BuildConfig.DEBUG` 分支里。 */
@Composable
internal fun ControlTimelineDebugSection(modifier: Modifier = Modifier) {
    val entries = ControlTimelineBus.snapshot()
    Column(modifier = modifier) {
        SectionHeader("调试 · 控车时间线")
        MilanCard(padding = 12.dp) {
            Column {
                if (entries.isEmpty()) {
                    Text(
                        "暂无在途指令记录",
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanTertiary,
                    )
                } else {
                    entries.forEach { entry ->
                        Text(
                            formatTimelineEntry(entry),
                            style = MaterialTheme.typography.labelSmall,
                            color = MilanSecondary,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(MilanSpacing.section))
    }
}
