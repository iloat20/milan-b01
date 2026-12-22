package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milan.b01.BuildConfig
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.ui.components.maskPhone
import com.milan.b01.ui.data.DataUiState
import com.milan.b01.ui.data.EnergyHero
import com.milan.b01.ui.data.OverviewHero
import com.milan.b01.ui.data.formatKm
import com.milan.b01.ui.data.formatNumber
import com.milan.b01.ui.data.mileageWindowTitle
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.profile.ProfileContent
import com.milan.b01.ui.theme.MilanWarningAccent

/**
 * 首页底部的「用车数据」「我的」两块折叠卡。
 *
 * 数据卡只复用概览主卡的三项数字，我的卡复用 [ProfileContent]；
 * 默认只占一行摘要，展开后才付出卡片高度。数据和设置已经在这张首页里，
 * 不再保留底栏或全屏页入口；取数状态由 [com.milan.b01.ui.home.HomeScreen] 统一持有。
 */
@Composable
internal fun HomeMoreSections(
    dataState: DataUiState,
    /** 点开：走 15 分钟保鲜期，连续开关不会每次都打接口。 */
    onOpenData: () -> Unit,
    /** 卡片里的“刷新/重试”：显式强制取数。 */
    onRefreshData: () -> Unit,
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
            icon = MilanIconKind.Data,
            title = "用车数据",
            subtitle = dataSubtitle(dataState),
            expanded = expanded == "data",
            onToggle = {
                val opening = expanded != "data"
                toggle("data")
                // 点开先看 15 分钟内的缓存；真的过期才取数。收起、页面恢复都不打接口。
                if (opening) onOpenData()
            },
        ) {
            HomeDataCards(
                state = dataState,
                onRefresh = onRefreshData,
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
 * 首页数据卡：只保留综合能耗、近 7 天里程、车辆累计三项。
 *
 * 趋势、充电、用电构成、控车事件与原始字段都属于“点开再看”的明细，
 * 不再堆进首页折叠区；这里只回答“现在大概多少、最近跑了多少、总共跑了多少”。
 */
@Composable
internal fun HomeDataCards(
    state: DataUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val report = state.report

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        if (report != null && !report.isEmpty) {
            EnergyHero(
                report = report,
                nowMs = state.nowMs,
                totalLabel = "车辆累计",
            )
        } else {
            // 加载 / 失败 / 空数据仍复用概览段的既有状态，不在首页另造一套。
            OverviewHero(state, onRefresh)
        }

        if (state.error != null && report?.hasAnyData == true) {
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
            else -> "点开刷新"
        }
    }
    val prefix = when {
        state.error != null -> "刷新失败 · "
        state.reportStale -> "上次数据 · "
        else -> ""
    }
    val parts = buildList {
        report.derivedAverageConsumption?.let { consumption ->
            // 车端没给综合能耗、按"累计能耗÷总里程"推算时写明口径；车端字段存在时不加后缀。
            val note = if (report.averageConsumption == null) "（累计能耗÷总里程）" else ""
            add("${formatNumber(consumption, 1)} kWh/100km$note")
        }
        report.recentMileageKm?.let {
            add("${mileageWindowTitle(report, state.nowMs)} ${formatKm(it)}")
        }
        report.totalMileageKm?.let { add("累计 ${formatKm(it)}") }
    }
    return prefix + parts.joinToString(" · ").ifBlank { "暂无数据" }
}
