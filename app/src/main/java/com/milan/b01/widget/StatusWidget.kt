package com.milan.b01.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.DpSize
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.SizeMode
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
import androidx.glance.layout.Box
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
import com.milan.b01.work.StatusRefreshWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg = ColorProvider(Color(0xFF101215))
private val Track = ColorProvider(Color(0xFF1E2126))
private val Primary = ColorProvider(Color(0xFF4C8DFF))
private val Green = ColorProvider(Color(0xFF42D392))
private val Strong = ColorProvider(Color(0xFFF5F7FA))
private val Muted = ColorProvider(Color(0xFF8A8F98))
private val Dim = ColorProvider(Color(0xFF6C727C))
private val Warn = ColorProvider(Color(0xFFFF9AA2))

/** 4×2 小组件内容区可用宽度（250dp 减去左右 16dp 内边距）。 */
private val TRACK_WIDTH = 210.dp

/** 支持 2×2 与 4×2 两种尺寸，按实际宽度切换紧凑布局。 */
private val COMPACT_SIZE = DpSize(110.dp, 110.dp)
private val WIDE_SIZE = DpSize(250.dp, 110.dp)

/**
 * 4×2 车况小组件：电量环条 + 续航 + 状态，右上角可直接刷新。
 *
 * 数据来自 [StatusMirror]（同步 SharedPreferences），因此小组件绘制不需要网络与登录态。
 */
class StatusWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(COMPACT_SIZE, WIDE_SIZE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { Content() }
    }

    @Composable
    private fun Content() {
        val size = LocalSize.current
        val compact = size.width < 180.dp
        val context = LocalContext.current
        val snapshot = StatusMirror.peek(context)
        val soc = (snapshot?.soc ?: 0).coerceIn(0, 100)
        val charging = snapshot?.charging == true
        val fill = if (charging) Green else Primary
        val statusText = when {
            charging -> "充电中"
            snapshot?.locked == true -> "已上锁"
            snapshot?.locked == false -> "未上锁"
            else -> "已连接"
        }
        val statusColor = when {
            charging -> Green
            snapshot?.locked == false -> Primary
            else -> Muted
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(Bg)
                .padding(16.dp),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        (snapshot?.name ?: "我的 B01").uppercase(Locale.getDefault()),
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Muted),
                    )
                    Spacer(GlanceModifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (snapshot?.soc == null) "--" else soc.toString(),
                            style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Strong),
                        )
                        Text(
                            "%",
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Dim),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (!compact) {
                        Text(
                            snapshot?.rangeKm?.let { "$it km" } ?: "-- km",
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Strong),
                        )
                        Spacer(GlanceModifier.height(3.dp))
                    }
                    Text(
                        statusText,
                        style = TextStyle(fontSize = 11.sp, color = statusColor),
                    )
                }
            }

            Spacer(GlanceModifier.height(12.dp))

            Row(
                modifier = GlanceModifier
                    .width(trackWidth(size.width))
                    .height(8.dp)
                    .background(Track)
                    .cornerRadius(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = GlanceModifier
                        .width(barWidth(soc, size.width))
                        .height(8.dp)
                        .background(fill)
                        .cornerRadius(4.dp),
                ) {}
            }

            Spacer(GlanceModifier.height(12.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (compact) {
                        snapshot?.error?.let { "同步失败" } ?: timeText(snapshot?.updatedAtMs ?: 0)
                    } else {
                        snapshot?.error ?: snapshot?.let { "更新于 " + timeText(it.updatedAtMs) } ?: "尚未同步"
                    },
                    style = TextStyle(
                        fontSize = 10.sp,
                        color = if (snapshot?.error != null) Warn else Dim,
                    ),
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(8.dp))
                Column(
                    modifier = GlanceModifier
                        .background(Track)
                        .cornerRadius(10.dp)
                        .clickable(actionRunCallback<RefreshAction>())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("刷新", style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, color = Primary))
                }
            }
        }
    }

    /** Glance 不支持按比例填充，按组件实际宽度换算条宽。 */
    private fun trackWidth(widgetWidth: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp {
        val available = (widgetWidth.value - 32f).coerceAtMost(TRACK_WIDTH.value)
        return available.coerceAtLeast(60f).dp
    }

    private fun barWidth(soc: Int, widgetWidth: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp {
        val track = trackWidth(widgetWidth).value
        return (track * soc.coerceIn(0, 100) / 100f).coerceAtLeast(4f).dp
    }

    private fun timeText(atMs: Long): String =
        if (atMs <= 0) "--:--" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(atMs))
}

/** 小组件"刷新"按钮：触发一次后台刷新。 */
class RefreshAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: androidx.glance.action.ActionParameters,
    ) {
        StatusRefreshWorker.refreshNow(context)
        StatusWidget().updateAll(context)
    }
}

class StatusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatusWidget()
}
