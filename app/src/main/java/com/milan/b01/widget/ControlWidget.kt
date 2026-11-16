package com.milan.b01.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.milan.b01.data.StatusMirror
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.work.ControlWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg = ColorProvider(Color(0xFF101215))
private val Chip = ColorProvider(Color(0xFF1A1D21))
private val ChipActive = ColorProvider(Color(0xFF1B2A42))
private val Primary = ColorProvider(Color(0xFF4C8DFF))
private val Green = ColorProvider(Color(0xFF42D392))
private val Strong = ColorProvider(Color(0xFFF5F7FA))
private val Muted = ColorProvider(Color(0xFF8A8F98))
private val Dim = ColorProvider(Color(0xFF6C727C))

/**
 * 4×2 快捷控制小组件：一个门锁开关 + 开后备箱 + 空调。
 *
 * 点击不打开 App，直接把指令交给 [ControlWorker]，与磁贴共用同一条后台链路。
 */
class ControlWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { Content() }
    }

    @Composable
    private fun Content() {
        val context = LocalContext.current
        val snapshot = StatusMirror.peek(context)
        val locked = snapshot?.locked
        val acOn = snapshot?.acOn == true
        val lockCommand = if (locked == true) "解锁" else "上锁"
        val acCommand = if (acOn) "关空调" else "开空调"

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Bg)
                .padding(14.dp),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    snapshot?.name ?: "我的 B01",
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Strong),
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                )
                Text(
                    when {
                        locked == true -> "已上锁"
                        locked == false -> "未上锁"
                        else -> "未同步"
                    },
                    style = TextStyle(
                        fontSize = 10.sp,
                        color = when (locked) {
                            true -> Green
                            false -> Primary
                            null -> Dim
                        },
                    ),
                )
                Spacer(GlanceModifier.width(8.dp))
                Text(
                    timeText(snapshot?.updatedAtMs ?: 0L),
                    style = TextStyle(fontSize = 10.sp, color = Dim),
                )
            }

            Spacer(GlanceModifier.height(10.dp))

            Row(modifier = GlanceModifier.fillMaxWidth()) {
                ActionChip(
                    label = lockCommand,
                    command = lockCommand,
                    background = if (locked == true) ChipActive else Chip,
                    foreground = if (locked == true) Green else Primary,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Spacer(GlanceModifier.width(8.dp))
                ActionChip(
                    label = "后备箱",
                    command = "开后备箱",
                    background = Chip,
                    foreground = Strong,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Spacer(GlanceModifier.width(8.dp))
                ActionChip(
                    label = acCommand,
                    command = acCommand,
                    background = if (acOn) ChipActive else Chip,
                    foreground = if (acOn) Primary else Strong,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        }
    }

    @Composable
    private fun ActionChip(
        label: String,
        command: String,
        background: ColorProvider,
        foreground: ColorProvider,
        modifier: GlanceModifier,
    ) {
        Column(
            modifier = modifier
                .height(52.dp)
                .background(background)
                .cornerRadius(14.dp)
                .clickable(
                    actionRunCallback<ControlAction>(
                        actionParametersOf(KEY_COMMAND to command),
                    ),
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = foreground),
                maxLines = 1,
            )
        }
    }

    private fun timeText(atMs: Long): String =
        if (atMs <= 0) "--:--" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(atMs))
}

internal val KEY_COMMAND = ActionParameters.Key<String>("command")

/** 小组件按钮：把指令交给后台 [ControlWorker]，完成后刷新小组件状态。 */
class ControlAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val label = parameters[KEY_COMMAND] ?: return
        val command = ControlCommands.byLabel(label) ?: return
        ControlWorker.enqueue(context, command)
        ControlWidget().updateAll(context)
    }
}

class ControlWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ControlWidget()
}
