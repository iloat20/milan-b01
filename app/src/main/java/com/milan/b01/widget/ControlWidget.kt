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
import androidx.glance.appwidget.provideContent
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
import androidx.glance.appwidget.updateAll
import com.milan.b01.data.StatusMirror
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.work.ControlWorker

/**
 * 4×2 快捷控制小组件：上锁 / 解锁 / 空调。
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
        val acOn = snapshot?.acOn == true
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ColorProvider(BG))
                .padding(14.dp),
        ) {
            Text(
                text = "快捷控制",
                style = TextStyle(color = ColorProvider(TEXT_MUTED), fontSize = 12.sp),
            )
            Spacer(GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                ActionChip("上锁", "上锁", GLANCE_ACCENT)
                Spacer(GlanceModifier.width(8.dp))
                ActionChip("解锁", "解锁", GLANCE_ACCENT)
                Spacer(GlanceModifier.width(8.dp))
                ActionChip(if (acOn) "关空调" else "开空调", if (acOn) "关空调" else "开空调", GLANCE_GREEN)
            }
        }
    }

    @Composable
    private fun ActionChip(label: String, command: String, color: Color) {
        val params = actionParametersOf(KEY_COMMAND to command)
        Column(
            modifier = GlanceModifier
                .background(ColorProvider(color))
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .clickable(actionRunCallback<ControlAction>(params)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = TextStyle(color = ColorProvider(TEXT_PRIMARY), fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
        }
    }

    companion object {
        val KEY_COMMAND = ActionParameters.Key<String>("command")
        private val BG = Color(0xFF101215)
        private val TEXT_PRIMARY = Color(0xFFFFFFFF)
        private val TEXT_MUTED = Color(0xFF8A8F98)
        private val GLANCE_ACCENT = Color(0xFF1E3350)
        private val GLANCE_GREEN = Color(0xFF12301F)
    }
}

class ControlAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val label = parameters[ControlWidget.KEY_COMMAND] ?: return
        val command = ControlCommands.byLabel(label) ?: return
        ControlWorker.enqueue(context, command)
        ControlWidget().updateAll(context)
    }
}

class ControlWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ControlWidget()
}
