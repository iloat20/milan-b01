package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milan.b01.BuildConfig
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.ui.data.ChargingSection
import com.milan.b01.ui.data.ControlEventCard
import com.milan.b01.ui.data.DataUiState
import com.milan.b01.ui.data.EnergyBreakdownCard
import com.milan.b01.ui.data.MileageSection
import com.milan.b01.ui.data.OverviewHero
import com.milan.b01.ui.data.RawFields
import com.milan.b01.ui.data.ReportUpdatedLine
import com.milan.b01.ui.data.VehicleTotalsCard
import com.milan.b01.ui.data.WeeklyTrendSection
import com.milan.b01.ui.data.dataPageVisibility
import com.milan.b01.ui.data.formatKm
import com.milan.b01.ui.data.formatNumber
import com.milan.b01.ui.data.relativeTime
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.profile.ProfileContent
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanWarningAccent

/**
 * 首页底部的「用车数据」「我的」两块折叠卡。
 *
 * 数据卡复用数据页的概览/趋势/充电卡片，我的卡复用 [ProfileContent]；
 * 默认只占一行摘要，展开后才付出完整卡片高度。数据和设置已经在这张首页里，
 * 不再保留底栏或全屏页入口；取数状态由 [com.milan.b01.ui.home.HomeScreen] 统一持有。
 */
@Composable
internal fun HomeMoreSections(
    dataState: DataUiState,
    onRefreshData: () -> Unit,
    onToggleRawFields: () -> Unit,
) {
    // 旋转/字体缩放后仍保持用户正在看的那一块，不因配置变更把卡片全部收起。
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    fun toggle(section: String) {
        expanded = if (expanded == section) null else section
    }

    val context = LocalContext.current
    val sessionRepository = remember(context) { AppUseCases.of(context).session }
    val stored by sessionRepository.session.collectAsStateWithLifecycle(initialValue = null)
    val profileLine = listOfNotNull(
        stored?.selectedNickname?.ifBlank { null } ?: "零跑 B01",
        maskPhone(stored?.phone),
        "v${BuildConfig.VERSION_NAME}",
    ).joinToString(" · ")

    Column(modifier = Modifier.fillMaxWidth()) {
        HomeSectionRow(
            icon = MilanIconKind.Chart,
            title = "用车数据",
            subtitle = dataSubtitle(dataState),
            expanded = expanded == "data",
            onToggle = { toggle("data") },
        ) {
            HomeDataCards(
                state = dataState,
                onRefresh = onRefreshData,
                onToggleRawFields = onToggleRawFields,
            )
        }
        HomeSectionRow(
            icon = MilanIconKind.Person,
            title = "我的",
            subtitle = profileLine,
            expanded = expanded == "profile",
            onToggle = { toggle("profile") },
        ) {
            ProfileContent()
        }
    }
}

/**
 * 首页数据卡：日常主数字、趋势、充电，以及需要核对时的原始字段与控车事件。
 * 卡片顺序与 DataScreen 保持一致，用户展开后不会看到两套排序。
 */
@Composable
internal fun HomeDataCards(
    state: DataUiState,
    onRefresh: () -> Unit,
    onToggleRawFields: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibility = dataPageVisibility(state)
    val report = state.report

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                dataFreshness(state),
                style = MaterialTheme.typography.labelSmall,
                color = MilanTertiary,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onRefresh,
                enabled = !state.isLoading,
            ) {
                Text(
                    if (state.isLoading) "刷新中…" else "刷新",
                    color = MilanText,
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        if (!visibility.skipOverviewHero) {
            OverviewHero(state, onRefresh)
        }

        if (report != null) {
            if (report.mileageTrend.isNotEmpty()) {
                MileageSection(report, state.nowMs)
            }
            if (report.weeklyTrend.isNotEmpty()) {
                WeeklyTrendSection(report, state.nowMs)
            }
            if (report.composition.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                EnergyBreakdownCard(report)
            }
        }

        Spacer(Modifier.height(14.dp))
        ChargingSection(state)

        if (report != null && report.hasVehicleTotals) {
            Spacer(Modifier.height(14.dp))
            VehicleTotalsCard(report, state)
        }

        if (state.controlSummary.hasAny) {
            Spacer(Modifier.height(14.dp))
            ControlEventCard(state.controlSummary, state.windowDays, state.nowMs)
        }

        if (report != null && report.rawFields.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            RawFields(
                report = report,
                expanded = state.rawFieldsVisible,
                onToggle = onToggleRawFields,
            )
        }

        if (report != null && report.capturedAtMs > 0) {
            ReportUpdatedLine(report)
        }

        if (state.error != null && visibility.hasAnyData) {
            Text(
                "数据刷新失败：${state.error}",
                style = MaterialTheme.typography.labelSmall,
                color = MilanWarningAccent,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

internal fun dataSubtitle(state: DataUiState): String {
    val report = state.report
    if (report == null) {
        return when {
            state.isLoading -> "同步中…"
            state.error != null -> "读取失败"
            else -> "暂无数据"
        }
    }
    val prefix = when {
        state.error != null -> "刷新失败 · "
        state.reportStale -> "上次数据 · "
        else -> ""
    }
    val parts = buildList {
        report.derivedAverageConsumption?.let { add("${formatNumber(it, 1)} kWh/100km") }
        when {
            report.todayMileageKm != null -> add("今日 ${formatKm(report.todayMileageKm)}")
            report.recentMileageKm != null -> add("近 7 天 ${formatKm(report.recentMileageKm)}")
        }
        if (state.serverSessions.isNotEmpty()) add("充电 ${state.serverSessions.size} 次")
        // 折叠状态也要能判断这组数字有多旧；展开后的完整时间仍在卡头。
        val atMs = state.loadedAtMs.takeIf { it > 0 } ?: report.capturedAtMs.takeIf { it > 0 }
        atMs?.let { add("更新 ${relativeTime(it, state.nowMs)}") }
    }
    return prefix + parts.joinToString(" · ").ifBlank { "暂无数据" }
}

private fun dataFreshness(state: DataUiState): String {
    val atMs = state.loadedAtMs.takeIf { it > 0 } ?: state.report?.capturedAtMs?.takeIf { it > 0 }
    return when {
        state.reportStale -> atMs?.let { "上次成功更新 ${relativeTime(it, state.nowMs)}" }
            ?: "显示上次成功的数据"
        state.report != null -> atMs?.let { "更新于 ${relativeTime(it, state.nowMs)}" }
            ?: "已更新"
        state.isLoading -> "同步中…"
        else -> "暂无数据"
    }
}

private fun maskPhone(phone: String?): String? {
    if (phone.isNullOrBlank() || phone.length < 7) return null
    return phone.take(3) + "****" + phone.takeLast(4)
}
