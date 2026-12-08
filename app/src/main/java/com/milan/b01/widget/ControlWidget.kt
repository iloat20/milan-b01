package com.milan.b01.widget

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ColorFilter
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.milan.b01.R
import com.milan.b01.app.MainActivity
import com.milan.b01.data.ChargeState
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.VerificationPhase
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.control.ControlFeedback
import com.milan.b01.ui.control.ControlFeedbackCopy
import com.milan.b01.ui.control.ControlFeedbackPhase
import com.milan.b01.ui.control.controlFeedback
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.icons.actionSurfaceImageRes
import com.milan.b01.work.ControlWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* 颜色与圆角全部来自 [WidgetTokens]（即 `ui/theme` 的令牌），这里只保留布局语义上的短别名。 */
private val Bg = WidgetTokens.background
private val Primary = WidgetTokens.primary
private val Green = WidgetTokens.success
private val Track = WidgetTokens.track
private val Muted = WidgetTokens.secondary
private val Dim = WidgetTokens.tertiary
private val Danger = WidgetTokens.error

/**
 * 4×2 控车小组件（理想式信息优先）：续航/时间 + 锁止·后备箱·空调摘要 + 四个一级动作。
 *
 * - 四个动作与首页快捷行一致（锁 / 空调 / 后备箱 / 寻车），图标下 9sp 动作名，点了直接下发；
 * - 顶部区分“车况 HH:mm”与“控车 HH:mm”：后者只翻转了控制字段，SOC/续航仍是上一条快照；
 * - 控车后 Worker 补拉两遍车况（见 `ControlWorker.refreshStatusOnce`），数字通常已跟着更新；
 * - 动作图标按当前状态点亮：已上锁 / 空调开 / 后备箱开变绿，其余次级灰。
 */
class ControlWidget : GlanceAppWidget(R.layout.widget_error) {

    /**
     * 固定 4×2 单尺寸：`SizeMode.Exact` 在部分启动器/首次绑定阶段只给 `DpSize.Unspecified`，`width(NaN.dp)` 会让组合失败；
     * 电量条宽度改按 250dp - 28dp 固定算，`widget_error` 兜底布局保证失败也不掉占位。
     */
    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { Content() }
    }

    @Composable
    private fun Content() {
        val context = LocalContext.current
        // 镜像坏了不能让整块小组件掉进 widget_error：读失败按“没有车况”画，至少保持可点与可读。
        val snapshot = runCatching { StatusMirror.peek(context) }
            .onFailure { Log.e("Milan", "widget snapshot read failed", it) }
            .getOrNull()
        val locked = snapshot?.locked
        val trunkOpen = snapshot?.trunkOpen
        val pending = snapshot?.pendingLabel
        val queued = snapshot?.queuedLabel
        // 待裁决：指令可能已经到车端，也可能没有。此时按钮必须置灰——再点一次就是"可能下发两遍"。
        val uncertain = snapshot?.uncertainLabel
        // 已发出但车辆没确认：确定发出过，同样不能允许再点。
        val verification = snapshot?.verification?.takeIf { it.phase == VerificationPhase.WAITING }
        val lockCommand = ControlWidgetCopy.lockCommandLabel(locked)
        val charging = snapshot?.charging == true
        val acCommand = when (snapshot?.acOn) {
            true -> "关空调"
            false -> "开空调"
            null -> null
        }
        // 与首页快捷行同四个动作：锁 / 空调 / 后备箱 / 寻车（不再塞充电/哨兵）。
        val trunkCommand = ControlWidgetCopy.trunkCommandLabel(trunkOpen)
        val findCarCommand = ControlCommands[CommandKey.Static.HONK]
        // 有指令在途（排队/执行/待裁决）时整排按钮都不可点：
        // 以前只判了 uncertain，导致"已排队/执行中"期间界面看着能点，点了才被 enqueue 拒掉，
        // 用户以为是自己没点上（与首页四宫格 actionsEnabled 的判定保持一致）。
        val actionsEnabled = pending == null && queued == null && uncertain == null &&
            verification == null && (snapshot?.verificationExtraCount ?: 0) == 0
        // 电量条按 SOC 填充；没有快照时只留空轨道，不画一个 0% 的假进度。
        // 用 Glance 的原生 LinearProgressIndicator，而不是自己算 px/dp：
        // 启动器给的 4×2 实际宽度可能是 280dp 而不是标称 250dp，固定宽度会少填一截。
        val socFraction = (snapshot?.soc ?: 0).coerceIn(0, 100) / 100f
        // 小组件与首页/磁贴共用同一套相位判定；这里只负责把相位压成一行。
        val feedback = snapshot?.controlFeedback()
        val status = ControlWidgetCopy.statusText(
            pending = pending,
            queued = queued,
            uncertain = uncertain,
            unconfirmed = verification?.label,
            extraUnconfirmed = snapshot?.verificationExtraCount ?: 0,
            message = snapshot?.controlMessage,
            charging = snapshot?.charging == true,
            chargeState = snapshot?.chargeState,
            locked = locked,
            error = snapshot?.error,
            feedback = feedback,
            startedAtMs = snapshot?.pendingAtMs ?: 0L,
        )
        val statusTone = statusColor(
            active = (pending ?: queued ?: uncertain ?: verification?.label) != null ||
                (snapshot?.verificationExtraCount ?: 0) > 0,
            message = snapshot?.controlMessage,
            charging = snapshot?.charging == true,
            chargeState = snapshot?.chargeState,
            locked = locked,
            error = snapshot?.error,
        )
        // 后备箱/空调是控车后最先被翻转的字段，单独一行摘要；没有上报时留空，不猜。
        val detail = ControlWidgetCopy.vehicleDetail(trunkOpen, snapshot?.acOn)
        val freshness = freshnessLabel(snapshot)

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Bg)
                .cornerRadius(WidgetTokens.radiusCard)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            // 桌面给的高度常常比 4×2 的标称值高，内容垂直居中才不会上挤下空。
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 顶部整块点击打开 App；只有下面的四个动作会直接下发，避免点续航误操作。
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity<MainActivity>()),
            ) {
                // 续航留在左边，车况整体（时间/锁止/后备箱空调摘要）放右边：
                // 一眼先看能跑多远，再看车现在怎么样；右侧三行共用一个右边界，不散在卡片中间。
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            snapshot?.rangeKm?.toString() ?: "--",
                            style = TextStyle(fontSize = scaledSp(30f), fontWeight = FontWeight.Bold, color = Primary),
                            maxLines = 1,
                        )
                        Spacer(GlanceModifier.width(3.dp))
                        Text(
                            "km",
                            style = TextStyle(fontSize = scaledSp(14f), fontWeight = FontWeight.Medium, color = Dim),
                            modifier = GlanceModifier.padding(top = 8.dp),
                        )
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    Column(horizontalAlignment = Alignment.End) {
                        if (freshness != null) {
                            Text(
                                freshness,
                                style = TextStyle(fontSize = scaledSp(9f), color = Dim),
                                maxLines = 1,
                            )
                        }
                        Spacer(GlanceModifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 状态点与状态文字同色：绿色=已锁/在充电，红色=失败，灰色=未锁/未同步。
                            Box(
                                modifier = GlanceModifier
                                    .size(6.dp)
                                    .background(statusTone)
                                    .cornerRadius(3.dp),
                            ) {}
                            Spacer(GlanceModifier.width(5.dp))
                            Text(
                                status,
                                style = TextStyle(
                                    fontSize = scaledSp(11f),
                                    fontWeight = FontWeight.Medium,
                                    color = statusTone,
                                ),
                                maxLines = 1,
                            )
                        }
                        if (detail != null) {
                            Spacer(GlanceModifier.height(2.dp))
                            Text(
                                detail,
                                style = TextStyle(fontSize = scaledSp(10f), color = Dim),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Spacer(GlanceModifier.height(4.dp))

            // 细电量条：容器只负责 3dp 高度，填充比例交给 LinearProgressIndicator 按实际宽度绘制。
            LinearProgressIndicator(
                socFraction,
                GlanceModifier
                    .fillMaxWidth()
                    .height(3.dp),
                Green,
                Track,
            )

            Spacer(GlanceModifier.height(4.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActionTile(
                    kind = WidgetIcons.lock(locked),
                    command = lockCommand,
                    label = ControlWidgetCopy.lockStateLabel(locked),
                    enabled = actionsEnabled && lockCommand != null,
                    // 形状跟着车况：已上锁画闭合锁（灰）、解锁画开口锁（绿）；
                    // 未知或在途（actionsEnabled=false）时压暗。
                    active = WidgetIcons.lockActive(locked),
                )
                Spacer(GlanceModifier.defaultWeight())
                ActionTile(
                    kind = WidgetIcons.climate,
                    command = acCommand,
                    label = ControlWidgetCopy.climateStateLabel(snapshot?.acOn),
                    enabled = actionsEnabled && acCommand != null,
                    active = snapshot?.acOn == true,
                )
                Spacer(GlanceModifier.defaultWeight())
                ActionTile(
                    kind = WidgetIcons.trunk(trunkOpen),
                    command = trunkCommand,
                    label = ControlWidgetCopy.trunkStateLabel(trunkOpen),
                    enabled = actionsEnabled && trunkCommand != null,
                    active = trunkOpen == true,
                )
                Spacer(GlanceModifier.defaultWeight())
                ActionTile(
                    kind = WidgetIcons.findCar,
                    command = findCarCommand.label,
                    label = "寻车",
                    enabled = actionsEnabled,
                    // 鸣笛是瞬动作，没有“开着”这回事，永远不点亮。
                    active = false,
                )
            }
        }
    }

    /**
     * 4×2 是固定高度：系统字号放大后 30sp 会把顶部续航和底部动作名直接裁掉。
     *
     * 这里按 `fontScale` 反算，让物理字号保持在 1.0 基准；系统字号小于 1 时不反向放大。
     * 这是固定高度小组件的止损方案，代价是不尊重大字号用户；真正支持大字号需要
     * `SizeMode.Responsive` + 4×3 组合，等真机三档截图确认后再做。
     */
    @Composable
    private fun scaledSp(base: Float): TextUnit {
        val fontScale = LocalContext.current.resources.configuration.fontScale
        return widgetFontSize(base, fontScale).sp
    }

    /**
     * 更新时间只回答“屏幕上的状态有多新”：控车成功 `lastControlAtMs` 更新显示“控车 HH:mm”，
     * 拉完车况 `updatedAtMs` 更新显示“车况 HH:mm”，不混成一个“刚刚更新”。
     */
    private fun freshnessLabel(snapshot: StatusSnapshot?): String? {
        if (snapshot == null) return null
        val controlAt = snapshot.lastControlAtMs
        val dataAt = snapshot.updatedAtMs
        val at = maxOf(controlAt, dataAt)
        if (at <= 0L) return null
        val prefix = if (controlAt > dataAt) "控车" else "车况"
        val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
        return "$prefix ${formatter.format(Date(at))}"
    }

    private fun statusColor(
        active: Boolean,
        message: String?,
        charging: Boolean,
        chargeState: Int?,
        locked: Boolean?,
        error: String?,
    ): ColorProvider = when {
        active -> Muted
        !message.isNullOrBlank() -> Danger
        charging -> Green
        chargeState == ChargeState.COMPLETED -> Green
        locked == true -> Green
        locked == false -> Muted
        !error.isNullOrBlank() -> Danger
        else -> Dim
    }

    @Composable
    private fun ActionTile(
        kind: MilanIconKind,
        command: String?,
        label: String,
        enabled: Boolean = true,
        /** 这个格子画出的车况是“开启/已确认”一侧（锁两个方向都算、空调开、后备箱开）→ 点亮成绿。 */
        active: Boolean = false,
        iconSize: Dp = 24.dp,
    ) {
        // 图标在上、9sp 动作名在下：只有图标时“后备箱/寻车”容易被读成彼此。
        val base = GlanceModifier.width(50.dp).height(52.dp)
        val modifier = if (enabled && command != null) {
            base.clickable(
                actionRunCallback<ControlAction>(
                    actionParametersOf(KEY_COMMAND to command),
                ),
            )
        } else {
            base
        }
        // 三态：整格功能开着/刚翻到目标一侧点亮成绿 → 其余暂不可点压暗 → 常态次级灰。
        // 点亮必须优先于禁用压暗：点完解锁的那一格要立刻变绿+开口锁，证明指令被接住；
        // 若先按 enabled 判 Dim，整段“已排队/执行中/待确认”里它一直是灰的，
        // 用户看到的就是“点了没反应”，直到收口才可能变绿。
        val tint = when {
            active -> Green
            !enabled -> Dim
            else -> Muted
        }
        val iconRes = actionSurfaceImageRes(kind) ?: R.drawable.ic_tesla_car
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Glance 没有 "enabled" 语义：禁用态 = 不挂点击回调 + 颜色压暗。
            // 状态未知（command == null）时也不挂回调，避免点出反向动作。
            Image(
                provider = ImageProvider(iconRes),
                contentDescription = command ?: label,
                modifier = GlanceModifier.size(iconSize),
                colorFilter = ColorFilter.tint(tint),
            )
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = label,
                maxLines = 1,
                style = TextStyle(
                    color = tint,
                    fontSize = scaledSp(9f),
                    fontWeight = FontWeight.Medium,
                ),
            )
        }
    }
}

/**
 * 固定高度小组件的字号反算：fontScale > 1 时缩小 sp，让物理字号保持 1.0 基准；
 * fontScale < 1 时不反向放大，保留用户主动缩小字号的意图。
 */
internal fun widgetFontSize(base: Float, fontScale: Float): Float =
    base / fontScale.coerceAtLeast(1f)

internal object ControlWidgetCopy {

    /**
     * 按钮文字写“车现在怎么样”，图标也是同一个车况；点一下是把它翻到另一侧。
     *
     * 0.4.13 起图标改为车况语义（闭合锁=已上锁、开口锁=未上锁），文字必须跟着车况走，
     * 否则会出现“开口锁 + 锁车”这种自相矛盾的格子。状态未知时写“门锁未知”，
     * 并由 `lockCommandLabel` 返回 null，按钮不挂点击回调。
     */
    fun lockStateLabel(locked: Boolean?): String = when (locked) {
        true -> "已上锁"
        false -> "未上锁"
        null -> "门锁未知"
    }

    fun lockCommandLabel(locked: Boolean?): String? = when (locked) {
        true -> "解锁"
        false -> "上锁"
        null -> null
    }

    /** 空调同理：文字写车况，命令标签仍是“开空调/关空调”。 */
    fun climateStateLabel(acOn: Boolean?): String = when (acOn) {
        true -> "空调开"
        false -> "空调关"
        null -> "空调未知"
    }

    /** 后备箱文字写车况；开着就发“关后备箱”，关着就发“开后备箱”，未知时禁用。 */
    fun trunkStateLabel(trunkOpen: Boolean?): String = when (trunkOpen) {
        true -> "后备箱开"
        false -> "后备箱关"
        null -> "后备箱未知"
    }

    fun trunkCommandLabel(trunkOpen: Boolean?): String? = when (trunkOpen) {
        true -> "关后备箱"
        false -> "开后备箱"
        null -> null
    }

    /** 状态行下的二级摘要：只放能从快照确认的后备箱/空调，缺失时留空。 */
    fun vehicleDetail(trunkOpen: Boolean?, acOn: Boolean?): String? {
        val parts = buildList {
            trunkOpen?.let { add(if (it) "后备箱未关" else "后备箱已关") }
            acOn?.let { add(if (it) "空调开" else "空调关") }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** 状态行只有一行位置：先答“等待分级词”，再答“车现在怎么样”，长文案只到冒号前。 */
    fun statusText(
        pending: String? = null,
        queued: String? = null,
        uncertain: String? = null,
        unconfirmed: String? = null,
        extraUnconfirmed: Int = 0,
        message: String? = null,
        charging: Boolean = false,
        chargeState: Int? = null,
        locked: Boolean? = null,
        error: String? = null,
        /** 统一出口算好的相位；为空时由下面几个旧参数回退构造，保证旧调用方不用改。 */
        feedback: ControlFeedback? = null,
        /** 指令进入在途相位的本机时刻；只用于等待时长分级。 */
        startedAtMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val phase = feedback ?: when {
            pending != null -> ControlFeedback(ControlFeedbackPhase.RUNNING, label = pending, startedAtMs = startedAtMs)
            queued != null -> ControlFeedback(ControlFeedbackPhase.QUEUED, label = queued)
            uncertain != null -> ControlFeedback(ControlFeedbackPhase.UNCERTAIN, label = uncertain)
            unconfirmed != null -> ControlFeedback(ControlFeedbackPhase.UNCONFIRMED, label = unconfirmed)
            extraUnconfirmed > 0 -> ControlFeedback(ControlFeedbackPhase.UNCONFIRMED, extraCount = extraUnconfirmed)
            !message.isNullOrBlank() -> ControlFeedback(ControlFeedbackPhase.INFO, message = message)
            else -> null
        }
        ControlFeedbackCopy.widgetStatus(phase, nowMs)?.let { return it }
        // 没有控车相位时，状态行只回答“车现在怎么样”。
        return when {
            charging -> "充电中"
            chargeState == ChargeState.COMPLETED -> "已充满"
            locked == true -> "已上锁"
            locked == false -> "未上锁"
            !error.isNullOrBlank() -> "同步失败"
            else -> "未同步"
        }
    }
}

internal val KEY_COMMAND = ActionParameters.Key<String>("command")

class ControlWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ControlWidget()
}

