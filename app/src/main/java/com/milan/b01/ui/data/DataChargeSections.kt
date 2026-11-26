package com.milan.b01.ui.data

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.data.ChargeSession
import com.milan.b01.data.ServerChargeSession
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanWarning

/**
 * 充电段：自上次充电、服务端记录、本地采样与空态。
 *
 * 本地与服务端是两种数据事实，不混排：服务端没有起止 SOC，就不画 SOC 区间。
 */

/**
 * 服务端充电总量：只对充电枪输出电量求和，供“充电记录”卡使用。
 *
 * 次数与最近一次在 0.3.88 删除充电摘要卡后已经没有消费方，不再保留死字段。
 */
internal fun sumServerChargeEnergy(sessions: List<ServerChargeSession>): Double =
    sessions.sumOf { it.energyKwh }

/**
 * 充电段整段渲染：合并页里紧接能耗内容，一次给出“自上次充电、习惯、记录”。
 *
 * 生产页面把它作为一个 LazyColumn item；服务端记录最多展示 8 条，整段组合量可控。
 */
@Composable
internal fun ChargingSection(state: DataUiState) {
    var rendered = false

    val since = state.sinceCharge
    if (since != null) {
        SinceChargeCard(since, state.nowMs)
        rendered = true
    }

    val serverSessions = state.serverSessions
    if (serverSessions.isNotEmpty()) {
        if (rendered) Spacer(Modifier.height(14.dp))
        // 单次记录没有“习惯”：平均、结构、时段都会退化成同一条记录，直接不显示。
        val showHabit = serverSessions.size >= MIN_HABIT_SESSIONS
        if (showHabit) {
            ChargingHabitCard(state)
            Spacer(Modifier.height(14.dp))
        }
        if (state.serverSessionsError != null) {
            Text(
                "充电历史刷新失败：${state.serverSessionsError}；下面是上次成功获取的记录。",
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarning,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        ServerChargeSection(state)
        rendered = true
    } else if (state.stats.rangeSessions.isNotEmpty()) {
        if (rendered) Spacer(Modifier.height(14.dp))
        if (state.serverSessionsError != null) {
            Text(
                "服务端充电记录读取失败：${state.serverSessionsError}；下面是本地采样。",
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarning,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        ChargeSection(state)
        rendered = true
    }

    if (!rendered) {
        if (state.isLoading) {
            LoadingBlock()
        } else if (state.serverSessionsError != null) {
            EmptySegment(
                title = "零跑服务器充电记录读取失败",
                detail = "${state.serverSessionsError}；下拉刷新重试。",
            )
        } else {
            EmptySegment(
                title = "近 ${state.windowDays} 天没有充电记录",
                detail = "零跑服务器与本地采样都没有返回完整充电记录；插枪后会自动生成。",
            )
        }
    }
}

/**
 * 充电空态：服务端与本地都没有记录时给一句可行动的说明。
 */
@Composable
internal fun EmptySegment(title: String, detail: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(MilanSurface)
            .padding(20.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Accent)
        Spacer(Modifier.height(6.dp))
        Text(detail, style = MaterialTheme.typography.bodySmall, color = Faint)
    }
}

/**
 * 本地充电采样：只展示 SOC 区间、时间与时长。
 *
 * 电量必须来自服务端充电记录（充电枪输出电量）；本地没有充电枪计量，
 * 不把 SOC 增量 × 电池容量折算成 kWh，也不拿它算平均功率或电费。
 */
@Composable
internal fun ChargeSection(state: DataUiState) {
    val week = state.stats.rangeSessions
    SectionCard(
        title = "本地充电采样",
        subtitle = if (week.isEmpty()) null else "近 ${state.windowDays} 天 ${week.size} 次",
    ) {
        val recent = week.take(6)
        recent.forEach { session ->
            key(session.startMs) {
                ChargeRow(session)
            }
        }
        if (week.size > recent.size) {
            Spacer(Modifier.height(10.dp))
            Text(
                "仅显示最近 ${recent.size} 次，共 ${week.size} 次",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "本地只有 SOC 与时间采样；电量需服务端记录，未按容量折算。",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )
    }
}

@Composable
internal fun ChargeRow(session: ChargeSession) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "电量 ${formatNumber(session.startSoc, 0)}% → ${formatNumber(session.endSoc, 0)}%",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    dayText(session.startMs),
                    if (session.endSampledLate) "时长未采样" else durationText(session.durationMs),
                    session.gainSoc.takeIf { it > 0 }?.let { "+${formatNumber(it, 0)}%" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
    }
}

/**
 * 服务端充电记录。
 *
 * 与 [ChargeSection] 的区别不是样式，而是**数据事实**：服务端没有起止 SOC，
 * 所以这里绝不画 SOC 区间，也不把本地会话混进来；电量为充电枪输出电量。
 */
@Composable
internal fun ServerChargeSection(state: DataUiState) {
    val sessions = state.serverSessions
    val energy = state.serverChargeEnergyKwh
    val subtitle = "零跑服务器 · ${sessions.size} 次"
    val shown = sessions.take(MAX_SERVER_CHARGES_SHOWN)

    SectionCard(title = "充电记录", subtitle = subtitle) {
        HeroStat(
            label = "近 ${state.windowDays} 天充入 · 枪端",
            value = "${formatNumber(energy)} kWh",
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        shown.forEach { session ->
            key(session.startMs) {
                ServerChargeRow(session)
            }
        }
        if (sessions.size > shown.size) {
            Spacer(Modifier.height(10.dp))
            Text(
                "仅显示最近 ${shown.size} 次，共 ${sessions.size} 次",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "服务端不含起止 SOC 与电费；电量为充电枪输出。",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
        )
    }
}

@Composable
internal fun ServerChargeRow(session: ServerChargeSession) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "${dayText(session.startMs)} · ${session.kind.label}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    durationText(session.durationMs),
                    session.averageKw?.let { "均 ${formatNumber(it)} kW" },
                ).joinToString(" · "),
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

private const val MAX_SERVER_CHARGES_SHOWN = 8

/** 少于两次记录时不展示“充电习惯”：单次样本没有平均、结构和时段可言。 */
private const val MIN_HABIT_SESSIONS = 2
