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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milan.b01.BuildConfig
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.ui.data.ChargingSection
import com.milan.b01.ui.data.ControlEventCard
import com.milan.b01.ui.data.DataIntent
import com.milan.b01.ui.data.DataUiState
import com.milan.b01.ui.data.DataViewModel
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
 * 默认只占一行摘要，展开后才付出完整卡片高度。这样看数据和设置不用再切 Tab，
 * 但底部原入口仍保留作全屏查看。
 */
@Composable
internal fun HomeMoreSections() {
    var expanded by remember { mutableStateOf<String?>(null) }
    fun toggle(section: String) {
        expanded = if (expanded == section) null else section
    }

    // 和 DataScreen 共用同一个 DataViewModel（默认 key 相同），首页先取到的数据
    // 切到数据页时直接复用；Refresh 有 24 小时新鲜度节流，不会每次回首页都打三组接口。
    val dataViewModel: DataViewModel = viewModel()
    val dataState by dataViewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(dataViewModel) {
        dataViewModel.onIntent(DataIntent.Refresh)
        onPauseOrDispose { }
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
                onRefresh = { dataViewModel.onIntent(DataIntent.ForceRefresh) },
                onToggleRawFields = { dataViewModel.onIntent(DataIntent.ToggleRawFields) },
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
 * 首页数据卡：只放日常看得懂的主数字、趋势与充电；原始字段、控车事件仍留在数据页。
 * 卡片顺序与 DataScreen 后半段保持一致，用户切到全屏页时不会看到两套排序。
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

private fun dataSubtitle(state: DataUiState): String {
    val report = state.report
    if (report == null) {
        return when {
            state.isLoading -> "同步中…"
            state.error != null -> "读取失败"
            else -> "暂无数据"
        }
    }
    val parts = buildList {
        report.derivedAverageConsumption?.let { add("${formatNumber(it, 1)} kWh/100km") }
        when {
            report.todayMileageKm != null -> add("今日 ${formatKm(report.todayMileageKm)}")
            report.recentMileageKm != null -> add("近 7 天 ${formatKm(report.recentMileageKm)}")
        }
        if (state.serverSessions.isNotEmpty()) add("充电 ${state.serverSessions.size} 次")
    }
    return parts.joinToString(" · ").ifBlank { "暂无数据" }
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
