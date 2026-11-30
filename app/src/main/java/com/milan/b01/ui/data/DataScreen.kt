package com.milan.b01.ui.data

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milan.b01.ui.components.MilanPullIndicator
import com.milan.b01.ui.components.rememberWideLayout
import com.milan.b01.ui.theme.MilanSpacing
import com.milan.b01.ui.theme.MilanWarning
import com.milan.b01.ui.theme.MilanWarningAccent

/**
 * 数据页入口：能耗、驾驶与充电合并为一页连续滚动。
 *
 * 分段实现按职责拆在 `DataOverviewSections` / `DataTrendSections` / `DataChargeSections`，
 * 本文件只保留"标题、下拉刷新、LazyColumn 分块"这层编排。
 *
 * 0.3.94 按用车顺序重排：主数字 → 每日里程 → 行程 → 周趋势 → 上周用电构成 →
 * 充电（自上次充电/习惯/记录）→ 车辆累计 → 远程操作 → 原始字段。
 * 充电不再排在“原始字段”之后；技术口径（累计、来源、原始字段）统一沉到页面后半段。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DataScreen(
    modifier: Modifier = Modifier,
    viewModel: DataViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 每次回到本页发 Refresh：LifecycleResumeEffect 负责 ON_RESUME 启动、
    // ON_PAUSE/离开组合时收尾；ViewModel 内部仍有 24 小时新鲜度节流。
    LifecycleResumeEffect(viewModel) {
        // 自动刷新用 Refresh：有请求在途就不打断（下拉刷新用 ForceRefresh）。
        viewModel.onIntent(DataIntent.Refresh)
        onPauseOrDispose { }
    }
    val listState = rememberLazyListState()
    val visibility = dataPageVisibility(state)

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = if (rememberWideLayout()) 28.dp else MilanSpacing.screen)
            .padding(top = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "用车",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "能耗、驾驶与充电",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }
            TextButton(
                onClick = { viewModel.onIntent(DataIntent.ForceRefresh) },
                enabled = !state.isLoading,
            ) {
                Text(if (state.isLoading) "刷新中…" else "刷新", color = Accent)
            }
        }

        DataFreshnessLine(state)
        Spacer(Modifier.height(16.dp))

        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { viewModel.onIntent(DataIntent.ForceRefresh) },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            indicator = { MilanPullIndicator(state.isLoading) },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 26.dp),
            ) {
                val report = state.report
                if (!visibility.skipOverviewHero) {
                    item(key = "overview-hero") {
                        OverviewHero(state) { viewModel.onIntent(DataIntent.ForceRefresh) }
                    }
                }

                if (report != null) {
                    // 没有每日里程点时不摆一张“车端还没有返回每日里程”的空卡；
                    // 有数据才占版面，这一页只给已经拿到的用车事实。
                    if (report.mileageTrend.isNotEmpty()) {
                        item(key = "overview-mileage") { MileageSection(report, state.nowMs) }
                    }
                    if (report.serverTrips.isNotEmpty()) {
                        item(key = "overview-trip-summary") {
                            TripSummaryCard(
                                trips = report.serverTrips,
                                expanded = state.tripsExpanded,
                                onToggle = { viewModel.onIntent(DataIntent.ToggleTrips) },
                            )
                        }
                    }
                    if (report.weeklyTrend.isNotEmpty()) {
                        item(key = "overview-weekly") { WeeklyTrendSection(report, state.nowMs) }
                    }
                    // 上周用电构成紧跟周趋势：同一段“电去哪了”的结论，不再被累计/原始字段隔开。
                    if (report.composition.isNotEmpty()) {
                        item(key = "overview-breakdown") {
                            Spacer(Modifier.height(14.dp))
                            EnergyBreakdownCard(report)
                        }
                    }
                }

                // 充电段：自上次充电 → 充电习惯（至少两次才成立）→ 充电记录。
                // 对电车用户来说这是“这箱电/最近怎么充”的核心事实，排在技术口径之前。
                item(key = "charge-all") {
                    Spacer(Modifier.height(14.dp))
                    ChargingSection(state)
                }

                if (report != null && report.hasVehicleTotals) {
                    item(key = "vehicle-totals") {
                        Spacer(Modifier.height(14.dp))
                        VehicleTotalsCard(report, state)
                    }
                }

                // 远程温控/哨兵是低频事件证据，放在用车数据之后，不让它占首屏。
                if (state.controlSummary.hasAny) {
                    item(key = "control-events") {
                        Spacer(Modifier.height(14.dp))
                        ControlEventCard(state.controlSummary, state.windowDays, state.nowMs)
                    }
                }

                if (report != null && report.rawFields.isNotEmpty()) {
                    item(key = "raw-fields") {
                        Spacer(Modifier.height(14.dp))
                        // 展开状态由 ViewModel 持有（DataIntent.ToggleRawFields）：以前用 remember，
                        // 切一次页面就收回，用户每次都要重新点开。
                        RawFields(
                            report = report,
                            expanded = state.rawFieldsVisible,
                            onToggle = { viewModel.onIntent(DataIntent.ToggleRawFields) },
                        )
                    }
                }

                if (report != null && report.capturedAtMs > 0) {
                    item(key = "report-updated") { ReportUpdatedLine(report) }
                }

                // 远端能耗失败但本页还有其它数据时，只在末尾提示，不遮挡已有内容。
                val note = state.error
                if (note != null && visibility.hasAnyData) {
                    item(key = "data-error-note") {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            when {
                                // 旧报表还在页面上时必须说清“这是上次成功的”，不能挂“本地记录”。
                                state.reportStale -> "远端刷新失败，当前显示上次成功获取的数据：$note"
                                state.errorFromLocal -> "本地记录加载失败：$note"
                                state.sourceQuality.isLocalOnly -> "仅本地数据：$note"
                                else -> "远端能耗数据加载失败：$note"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MilanWarningAccent,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 顶部新鲜度提示：用户先知道“这屏数字是什么时候的”，再决定要不要相信/刷新。
 *
 * 只在有明确时间或只有本地记录时出现；加载中、纯空态不占一行。
 */
@Composable
internal fun DataFreshnessLine(state: DataUiState) {
    val report = state.report
    val atMs = state.loadedAtMs.takeIf { it > 0 } ?: report?.capturedAtMs?.takeIf { it > 0 }
    val text = when {
        state.reportStale -> atMs?.let { "上次成功更新 ${relativeTime(it, state.nowMs)}" }
            ?: "当前显示上次成功获取的数据"
        report != null -> atMs?.let { "更新于 ${relativeTime(it, state.nowMs)}" }
        state.serverSessions.isEmpty() && state.sourceQuality.isLocalOnly -> "仅本地记录"
        else -> null
    }
    if (text != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = if (state.reportStale) MilanWarning else Faint,
        )
    }
}

/**
 * 数据页空态/顶部主卡/末尾错误提示共用的可见性判断。
 *
 * 以前三个布尔在 LazyColumn DSL 内各算一遍：只要漏改一处，就会出现
 * “页面只有充电记录，但顶部仍摆一块暂无能耗数据”这类不一致。
 */
internal data class DataPageVisibility(
    val hasOtherData: Boolean,
    val skipOverviewHero: Boolean,
    val hasAnyData: Boolean,
)

internal fun dataPageVisibility(state: DataUiState): DataPageVisibility {
    val report = state.report
    // 逐段行程是车端数据，但没有能耗数字：只有它时也不该先摆一块“暂无能耗数据”。
    val hasTrips = report?.serverTrips?.isNotEmpty() == true
    val hasOtherData = state.controlSummary.hasAny ||
        state.stats.rangeSessions.isNotEmpty() ||
        state.serverSessions.isNotEmpty() ||
        state.sinceCharge != null ||
        hasTrips
    return DataPageVisibility(
        hasOtherData = hasOtherData,
        // 只有充电/控车/行程记录、没有能耗报表时，不要先在顶部摆一块“暂无数据”再往下滚。
        skipOverviewHero = hasOtherData && (report == null || report.isEmpty),
        hasAnyData = (report?.hasAnyData == true) || hasOtherData,
    )
}
