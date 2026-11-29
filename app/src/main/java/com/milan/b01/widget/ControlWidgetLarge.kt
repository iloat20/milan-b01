package com.milan.b01.widget

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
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
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.control.controlFeedback
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.icons.actionSurfaceImageRes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg = WidgetTokens.background
private val TileBg = WidgetTokens.card
private val Primary = WidgetTokens.primary
private val Green = WidgetTokens.success
private val Track = WidgetTokens.track
private val Muted = WidgetTokens.secondary
private val Dim = WidgetTokens.tertiary
private val Danger = WidgetTokens.error

/**
 * 4×4 控车小组件：4×2 的信息头 + 六个一级动作（锁 / 空调 / 车窗 / 后备箱 / 充电 / 寻车）。
 *
 * 为什么单开一块而不是把 4×2 撑大：4×2 是用户已经放上桌面的版式，动它等于让所有人都重新验收；
 * 4×4 是新增的第二种尺寸，桌面同时放两块也不会互相影响（两块都读同一份 `StatusMirror`）。
 *
 * 六个键里有四个和 4×2 完全一致（同一套 `ControlWidgetCopy` 文案与 `WidgetIcons` 图标），
 * 新增的两个是车窗（关 ⇄ 通风）与充电（开始 ⇄ 停止）——这两件事在车外最常用，
 * 但 4×2 的宽度放不下第七个格子。
 */
class ControlWidgetLarge : GlanceAppWidget(R.layout.widget_error) {

    /** 与 4×2 同样用 `SizeMode.Single`：`Exact` 在部分启动器首次绑定时只给 `Unspecified`。 */
    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { Content() }
    }

    @Composable
    private fun Content() {
        val context = LocalContext.current
        val snapshot = runCatching { StatusMirror.peek(context) }
            .onFailure { Log.e("Milan", "large widget snapshot read failed", it) }
            .getOrNull()
        val locked = snapshot?.locked
        val trunkOpen = snapshot?.trunkOpen
        val pending = snapshot?.pendingLabel
        val queued = snapshot?.queuedLabel
        val uncertain = snapshot?.uncertainLabel
        val verification = snapshot?.verification?.takeIf { it.phase == VerificationPhase.WAITING }
        val lockCommand = ControlWidgetCopy.lockCommandLabel(locked)
        val charging = snapshot?.charging == true
        val chargeState = snapshot?.chargeState
        val acCommand = when (snapshot?.acOn) {
            true -> "关空调"
            false -> "开空调"
            null -> null
        }
        val trunkCommand = ControlWidgetCopy.trunkCommandLabel(trunkOpen)
        val windowCommand = ControlWidgetLargeCopy.windowCommandLabel(snapshot?.windowOpen)
        val chargeCommand = ControlWidgetLargeCopy.chargeCommandLabel(charging, chargeState)
        val findCarCommand = ControlCommands.byLabel("鸣笛寻车")
        // 与 4×2 同一判定：任何一条指令在途就整排不可点，避免"看着能点、点了被队列拒掉"。
        val actionsEnabled = pending == null && queued == null && uncertain == null &&
            verification == null && (snapshot?.verificationExtraCount ?: 0) == 0
        val socFraction = (snapshot?.soc ?: 0).coerceIn(0, 100) / 100f
        val feedback = snapshot?.controlFeedback()
        val status = ControlWidgetCopy.statusText(
            pending = pending,
            queued = queued,
            uncertain = uncertain,
            unconfirmed = verification?.label,
            extraUnconfirmed = snapshot?.verificationExtraCount ?: 0,
            message = snapshot?.controlMessage,
            charging = charging,
            chargeState = chargeState,
            locked = locked,
            error = snapshot?.error,
            feedback = feedback,
        )
        val statusTone = when {
            (pending ?: queued ?: uncertain ?: verification?.label) != null ||
                (snapshot?.verificationExtraCount ?: 0) > 0 -> Muted
            !snapshot?.controlMessage.isNullOrBlank() -> Danger
            charging -> Green
            chargeState == ChargeState.COMPLETED -> Green
            locked == true -> Green
            locked == false -> Muted
            !snapshot?.error.isNullOrBlank() -> Danger
            else -> Dim
        }
        val detail = ControlWidgetCopy.vehicleDetail(trunkOpen, snapshot?.acOn)
        val freshness = freshnessLabel(snapshot)

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Bg)
                .cornerRadius(WidgetTokens.radiusCard)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity<MainActivity>()),
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            snapshot?.rangeKm?.toString() ?: "--",
                            style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Primary),
                            maxLines = 1,
                        )
                        Spacer(GlanceModifier.width(3.dp))
                        Text(
                            "km",
                            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Dim),
                            modifier = GlanceModifier.padding(top = 8.dp),
                        )
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    Column(horizontalAlignment = Alignment.End) {
                        if (freshness != null) {
                            Text(freshness, style = TextStyle(fontSize = 9.sp, color = Dim), maxLines = 1)
                        }
                        Spacer(GlanceModifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = statusTone,
                                ),
                                maxLines = 1,
                            )
                        }
                        if (detail != null) {
                            Spacer(GlanceModifier.height(2.dp))
                            Text(detail, style = TextStyle(fontSize = 10.sp, color = Dim), maxLines = 1)
                        }
                    }
                }
            }

            Spacer(GlanceModifier.height(10.dp))

            LinearProgressIndicator(
                socFraction,
                GlanceModifier
                    .fillMaxWidth()
                    .height(3.dp),
                Green,
                Track,
            )

            Spacer(GlanceModifier.height(12.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LargeTile(
                    modifier = GlanceModifier.defaultWeight(),
                    kind = WidgetIcons.lock(locked),
                    command = lockCommand,
                    label = ControlWidgetCopy.lockStateLabel(locked),
                    enabled = actionsEnabled && lockCommand != null,
                    active = WidgetIcons.lockActive(locked),
                )
                Spacer(GlanceModifier.width(8.dp))
                LargeTile(
                    modifier = GlanceModifier.defaultWeight(),
                    kind = WidgetIcons.climate,
                    command = acCommand,
                    label = ControlWidgetCopy.climateStateLabel(snapshot?.acOn),
                    enabled = actionsEnabled && acCommand != null,
                    active = snapshot?.acOn == true,
                )
                Spacer(GlanceModifier.width(8.dp))
                LargeTile(
                    modifier = GlanceModifier.defaultWeight(),
                    kind = MilanIconKind.Window,
                    command = windowCommand,
                    label = ControlWidgetLargeCopy.windowStateLabel(snapshot?.windowOpen),
                    enabled = actionsEnabled && windowCommand != null,
                    active = snapshot?.windowOpen == true,
                )
            }

            Spacer(GlanceModifier.height(8.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LargeTile(
                    modifier = GlanceModifier.defaultWeight(),
                    kind = WidgetIcons.trunk(trunkOpen),
                    command = trunkCommand,
                    label = ControlWidgetCopy.trunkStateLabel(trunkOpen),
                    enabled = actionsEnabled && trunkCommand != null,
                    active = trunkOpen == true,
                )
                Spacer(GlanceModifier.width(8.dp))
                LargeTile(
                    modifier = GlanceModifier.defaultWeight(),
                    kind = MilanIconKind.Bolt,
                    command = chargeCommand,
                    label = ControlWidgetLargeCopy.chargeStateLabel(charging, chargeState),
                    enabled = actionsEnabled && chargeCommand != null,
                    active = charging,
                )
                Spacer(GlanceModifier.width(8.dp))
                LargeTile(
                    modifier = GlanceModifier.defaultWeight(),
                    kind = WidgetIcons.findCar,
                    command = findCarCommand?.label,
                    label = "寻车",
                    enabled = actionsEnabled && findCarCommand != null,
                    active = false,
                )
            }
        }
    }

    /** 与 4×2 同一条规则：控车时间与车况时间分开显示，不混成一个"刚刚更新"。 */
    private fun freshnessLabel(snapshot: StatusSnapshot?): String? {
        if (snapshot == null) return null
        val controlAt = snapshot.lastControlAtMs
        val dataAt = snapshot.updatedAtMs
        val at = maxOf(controlAt, dataAt)
        if (at <= 0L) return null
        val prefix = if (controlAt > dataAt) "控车" else "车况"
        return "$prefix " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
    }

    @Composable
    private fun LargeTile(
        modifier: GlanceModifier,
        kind: MilanIconKind,
        command: String?,
        label: String,
        enabled: Boolean,
        active: Boolean,
    ) {
        val base = modifier
            .height(64.dp)
            .background(TileBg)
            .cornerRadius(WidgetTokens.radiusTile)
        val modifier = if (enabled && command != null) {
            base.clickable(actionRunCallback<ControlAction>(actionParametersOf(KEY_COMMAND to command)))
        } else {
            base
        }
        val tint = when {
            !enabled -> Dim
            active -> Green
            else -> Muted
        }
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(actionSurfaceImageRes(kind) ?: R.drawable.ic_tesla_car),
                contentDescription = command ?: label,
                modifier = GlanceModifier.size(26.dp),
                colorFilter = ColorFilter.tint(tint),
            )
            Spacer(GlanceModifier.height(3.dp))
            Text(
                text = label,
                maxLines = 1,
                style = TextStyle(color = tint, fontSize = 10.sp, fontWeight = FontWeight.Medium),
            )
        }
    }
}

class ControlWidgetLargeReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ControlWidgetLarge()
}
