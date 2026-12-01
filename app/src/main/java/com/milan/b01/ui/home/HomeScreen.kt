package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationPhase
import com.milan.b01.ui.components.MilanIconButton
import com.milan.b01.ui.components.MilanNoticeCard
import com.milan.b01.ui.components.OpPasswordDialog
import com.milan.b01.ui.components.MilanPullIndicator
import com.milan.b01.ui.components.SkeletonLine
import com.milan.b01.ui.components.StatusBanner
import com.milan.b01.ui.components.rememberWideLayout
import com.milan.b01.ui.control.ControlFeedbackCopy
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSpacing
import com.milan.b01.ui.theme.MilanTertiary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.milan.b01.ui.theme.MilanText

/**
 * 首页 = 车辆状态 + 控车面板。
 * 信息架构参照特斯拉 App：纯黑背景、顶部电量/续航信息卡、四枚图标快捷动作、
 * 无卡片全宽列表行；高频操作一次点击可达，状态与动作保持"先看状态再点"的顺序。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(factory = homeViewModelFactory(LocalContext.current)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wide = rememberWideLayout()

    // 轮询只在页面可见（RESUMED）时跑：LifecycleResumeEffect 在 ON_RESUME 启动，
    // ON_PAUSE 或离开组合时执行 onPauseOrDispose，避免手写 repeatOnLifecycle/awaitCancellation。
    LifecycleResumeEffect(viewModel) {
        viewModel.onIntent(HomeIntent.Start)
        onPauseOrDispose {
            viewModel.onIntent(HomeIntent.Stop)
        }
    }

    HomeSurfaceHost(modifier = modifier) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { viewModel.onIntent(HomeIntent.Refresh) },
            modifier = Modifier.fillMaxSize(),
            indicator = { MilanPullIndicator(state.refreshing) },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = if (wide) 28.dp else MilanSpacing.screen)
                    .padding(top = 8.dp, bottom = 18.dp),
            ) {
                TopBar(
                    title = state.vehicle?.nickname?.ifBlank { DEFAULT_TITLE } ?: DEFAULT_TITLE,
                    vin = state.vehicle?.vin,
                    updatedAtMs = state.updatedAtMs,
                    source = state.statusSource.takeIf { state.status != null },
                    pollSeconds = state.pollSeconds,
                    refreshing = state.refreshing,
                    onRefresh = { viewModel.onIntent(HomeIntent.Refresh) },
                )

                // 数据旧只提示、不禁用控车：发一条指令本身就会唤醒车辆。
                FreshnessNotice(
                    capturedAtMs = state.updatedAtMs,
                    pollSeconds = state.pollSeconds,
                    onRefresh = { viewModel.onIntent(HomeIntent.Refresh) },
                    modifier = Modifier.padding(top = 8.dp),
                )

                // 控车反馈统一出口：提示条与持久卡片都从 ControlFeedbackCopy 取词，
                // 不再让首页一套、小组件一套、磁贴一套。
                ControlFeedbackCopy.banner(state.bannerFeedback())?.let { banner ->
                    if (banner.autoDismiss) {
                        LaunchedEffect(banner.message) {
                            delay(4_000)
                            viewModel.onIntent(HomeIntent.DismissControlMessage)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    StatusBanner(
                        message = banner.message,
                        failed = banner.failed,
                        onDismiss = { viewModel.onIntent(HomeIntent.DismissControlMessage) },
                        dismissible = banner.dismissible,
                    )
                }

                // "已发出，待车辆确认"不是成功、也不是失败：持久卡片，不自动消失。
                ControlFeedbackCopy.notice(state.noticeFeedback())?.let { notice ->
                    Spacer(Modifier.height(10.dp))
                    MilanNoticeCard(
                        title = notice.title,
                        description = notice.description,
                        actionLabel = notice.actionLabel,
                        onAction = {
                            if (notice.refresh) {
                                viewModel.onIntent(HomeIntent.Refresh)
                            } else {
                                viewModel.onIntent(HomeIntent.DismissVerification)
                            }
                        },
                        emphasized = notice.emphasized,
                    )
                }

                val status = state.status
                Spacer(Modifier.height(12.dp))

                if (status == null) {
                    if (state.loading) {
                        SkeletonHome()
                    } else {
                        MilanNoticeCard(
                            title = "还没读到车辆状态",
                            description = state.error ?: "下拉刷新试一次。",
                            actionLabel = "重新连接",
                            onAction = { viewModel.onIntent(HomeIntent.Refresh) },
                        )
                    }
                } else {
                    StatusHero(
                        status,
                        pendingVerification = state.verification?.phase == VerificationPhase.WAITING ||
                            state.verificationExtraCount > 0,
                    )
                    Spacer(Modifier.height(10.dp))

                    QuickControls(
                        status = status,
                        running = state.runningCommand,
                        uncertain = state.uncertainCommand,
                        verification = state.verification,
                        verificationExtraCount = state.verificationExtraCount,
                        onControl = { viewModel.onIntent(HomeIntent.Control(it)) },
                    )
                    Spacer(Modifier.height(12.dp))

                    HomeSections(
                        status = status,
                        running = controlGate(state),
                        wide = wide,
                        onControl = { viewModel.onIntent(HomeIntent.Control(it)) },
                    )
                }

                // 数据与「我的」不依赖车况：车辆状态读取失败时，设置入口仍要可达。
                Spacer(Modifier.height(12.dp))
                HomeMoreSections()

                state.error?.let { error ->
                    if (status != null) {
                        Spacer(Modifier.height(10.dp))
                        MilanNoticeCard(
                            title = "本次刷新失败",
                            description = error,
                            actionLabel = "重试",
                            onAction = { viewModel.onIntent(HomeIntent.Refresh) },
                            emphasized = true,
                        )
                    }
                }
            }
        }
    }

    state.pendingCommand?.let { command ->
        OpPasswordDialog(
            title = "输入操作密码",
            hint = "下发「${command.label}」需要零跑账号的操作密码。",
            hasPassword = false,
            onDismiss = { viewModel.onIntent(HomeIntent.CancelOpPassword) },
            onConfirm = { viewModel.onIntent(HomeIntent.SubmitOpPassword(it)) },
        )
    }
}

@Composable
internal fun TopBar(
    title: String,
    vin: String?,
    updatedAtMs: Long,
    source: HomeStatusSource?,
    pollSeconds: Int,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MilanText,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (vin != null) {
                    Text(
                        "VIN …${vin.takeLast(6)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanTertiary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("·", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
                    Spacer(Modifier.width(6.dp))
                }
                // 来源只给一个词，不解释通道：缓存比云端更旧，用略亮的次级色提示，不制造焦虑。
                source?.let {
                    Text(
                        it.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (it == HomeStatusSource.CACHE) MilanSecondary else MilanTertiary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("·", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
                    Spacer(Modifier.width(6.dp))
                }
                FreshnessIndicator(capturedAtMs = updatedAtMs, pollSeconds = pollSeconds)
            }
        }
        MilanIconButton(
            kind = MilanIconKind.Refresh, contentDescription = "刷新车况",
            onClick = onRefresh,
            enabled = !refreshing,
        )
    }
}

/**
 * 空调/车身/充电卡片沿用 `running != null` 表示"有指令在途，按钮禁用"。
 * 待裁决时借同一个开关把按钮关掉：塞一个永远不会等于任何指令名的哨兵值，
 * 效果是全部按钮禁用、但没有一张卡片显示成"某某执行中"。
 * （快速控车网格有专门的 `uncertain` 参数，不用哨兵。）
 */
private fun controlGate(state: HomeUiState): String? = when {
    state.runningCommand != null -> state.runningCommand
    state.uncertainCommand != null -> UNRESOLVED_GATE
    state.verification?.phase == VerificationPhase.WAITING -> UNRESOLVED_GATE
    state.verificationExtraCount > 0 -> UNRESOLVED_GATE
    else -> null
}

private const val UNRESOLVED_GATE = "（结果确认中）"

/** 大状态卡：电量与续航并列，SOC 条做视觉锚点，底部三个状态点。 */

@Composable
private fun SkeletonHome() {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SkeletonLine(196.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(4) { Spacer(Modifier.weight(1f)) }
        }
        SkeletonLine(64.dp)
        SkeletonLine(168.dp)
        SkeletonLine(168.dp)
    }
}

// ------------------------------------------------------------------ 状态派生

internal fun acOn(status: VehicleStatus): Boolean? =
    StatusMapper.parseBool(status.signals["acSwitch"])

internal fun acTemp(status: VehicleStatus): Double? =
    status.signals["acSetting"]?.trim()?.toDoubleOrNull()?.takeIf { it in 10.0..40.0 }

internal fun acSummary(status: VehicleStatus): String {
    val defrost = StatusMapper.climate(status.signals).defrost == true
    return when (acOn(status)) {
        // 温度未知时只报开关状态：以前这里回落成 "24°C"，等于替车上编了一个设定温度。
        true -> buildList {
            add("运行中")
            acTemp(status)?.let { add("${it.toInt()}°C") }
            if (defrost) add("除霜")
        }.joinToString(" · ")

        false -> if (defrost) "已关闭 · 除霜中" else "已关闭"
        null -> "状态未知"
    }
}

internal fun chargeSummary(status: VehicleStatus): String {
    val remain = status.chargeRemainMinutes
    return when {
        status.isCharging && remain != null -> "充电中 ${remainText(remain)}"
        status.isCharging -> "充电中"
        else -> status.chargeLabel
    }
}

internal fun chargeDetail(status: VehicleStatus): String {
    val remain = status.chargeRemainMinutes
    return when {
        status.isCharging && remain != null ->
            "预计${remainText(remain)}后充满（${etaText(remain)}）"
        status.isCharging -> "充电中 · 插枪中"
        else -> status.chargeLabel
    }
}

internal fun bodySummary(status: VehicleStatus): String {
    // 与 BodyCard 共用 openPanels：车门/前舱也是车身状态，不能只统计车窗和后备箱。
    val panels = openPanels(status)
    val doorsKnown = listOf(
        "lbcmDriverDoorStatus",
        "rbcmDriverDoorStatus",
        "lbcmLeftRearDoorStatus",
        "rbcmRightRearDoorStatus",
    ).all { key -> StatusMapper.parseBool(status.signals[key]) != null }
    // 前舱是两个厂商信号名，车端通常只给其中一个；`openPanels` 也是“任一即可”。
    // 这里不能要求两个同时存在，否则正常车也会永远显示“部分状态未知”。
    val hoodKnown = StatusMapper.parseBool(status.signals["hoodStatus"]) != null ||
        StatusMapper.parseBool(status.signals["fbcmHoodStatus"]) != null
    val windowsTrunkKnown = status.windowOpen != null && StatusMapper.trunkOpen(status.signals) != null
    return when {
        panels.isNotEmpty() -> "${panels.joinToString("、")}未关"
        // 缓存快照没有车门/前舱信号：没有证据就不能报“全部关闭”。
        !windowsTrunkKnown || !doorsKnown || !hoodKnown -> "部分状态未知"
        else -> "全部关闭"
    }
}

internal fun windowOpen(status: VehicleStatus): Boolean? = status.windowOpen

internal fun openPanels(status: VehicleStatus): List<String> {
    val signals = status.signals
    // 与 StatusMapper 用同一套归一：信号值可能带空格/大小写（"1 "、"True"），
    // 以前这里直接和 "1" 比较，未关的舱门会被漏报。
    fun isOpen(vararg keys: String): Boolean =
        keys.any { StatusMapper.parseBool(signals[it]) == true }
    return buildList {
        if (isOpen("lbcmDriverDoorStatus", "rbcmDriverDoorStatus", "lbcmLeftRearDoorStatus", "rbcmRightRearDoorStatus")) {
            add("车门未关")
        }
        if (isOpen("bbcmBackDoorStatus")) add("后备箱未关")
        if (isOpen("hoodStatus", "fbcmHoodStatus")) add("前舱未关")
        if (windowOpen(status) == true) add("车窗未关")
    }
}

internal fun remainText(minutes: Double): String {
    val total = minutes.toInt().coerceAtLeast(0)
    if (total < 60) return "约 $total 分钟"
    val hours = total / 60
    val rest = total % 60
    return if (rest == 0) "约 $hours 小时" else "约 $hours 小时 $rest 分钟"
}

internal fun etaText(minutes: Double): String {
    val at = System.currentTimeMillis() + (minutes * 60_000L).toLong()
    return CLOCK_FORMAT.format(Date(at))
}

internal fun gearText(gear: String?): String = when (gear?.trim()?.uppercase()) {
    null, "" -> "--"
    "0", "P", "PARK", "驻车" -> "P 挡"
    "1", "R" -> "R 挡"
    "2", "N" -> "N 挡"
    "3", "D" -> "D 挡"
    else -> gear
}

/** 日期格式化器复用：`etaText` 在重组里被调用，不必每次构造。 */
private val CLOCK_FORMAT = SimpleDateFormat("HH:mm", Locale.US)

private const val DEFAULT_TITLE = "我的 B01"


