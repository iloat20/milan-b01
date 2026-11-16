package com.milan.b01.widget

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.data.StatusCache
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.work.StatusRefreshWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val WidgetBg = ColorProvider(android.graphics.Color.parseColor("#0B0C0E"))
private val WidgetSurface = ColorProvider(android.graphics.Color.parseColor("#141619"))
private val Primary = ColorProvider(android.graphics.Color.parseColor("#4C8DFF"))
private val Green = ColorProvider(android.graphics.Color.parseColor("#42D392"))
private val Muted = ColorProvider(android.graphics.Color.parseColor("#8A8F98"))
private val Dim = ColorProvider(android.graphics.Color.parseColor("#6C727C"))

/** 桌面小组件：电量、续航、门锁与更新时间，点击刷新按钮走 WorkManager。 */
class StatusWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val cache = StatusCache(context)
        provideContent {
            val snapshot by cache.snapshot.collectAsState(initial = StatusSnapshot())
            WidgetContent(snapshot)
        }
    }
}

@androidx.compose.runtime.Composable
private fun WidgetContent(snapshot: StatusSnapshot) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetBg)
            .padding(14.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    snapshot.name,
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ColorProvider(android.graphics.Color.WHITE)),
                )
                Text(
                    snapshot.vin.takeLast(6).let { if (it.isEmpty()) "尚未刷新" else "VIN …$it" },
                    style = TextStyle(fontSize = 11.sp, color = Dim),
                )
            }
            Text(
                "刷新",
                modifier = GlanceModifier
                    .clickable(actionRunCallback<RefreshAction>())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                style = TextStyle(fontSize = 12.sp, color = Primary),
            )
        }

        Spacer(GlanceModifier.height(10.dp))

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(WidgetSurface)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                snapshot.soc?.let { "$it%" } ?: "--",
                style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = ColorProvider(android.graphics.Color.WHITE)),
            )
            Spacer(GlanceModifier.padding(horizontal = 6.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    snapshot.rangeKm?.let { "续航 $it km" } ?: "续航 --",
                    style = TextStyle(fontSize = 12.sp, color = Muted),
                )
                Text(
                    when {
                        snapshot.charging -> "充电中"
                        snapshot.locked == true -> "已上锁"
                        snapshot.locked == false -> "未上锁"
                        else -> "状态未知"
                    },
                    style = TextStyle(fontSize = 12.sp, color = if (snapshot.charging) Green else Muted),
                )
            }
        }

        Spacer(GlanceModifier.height(8.dp))

        Text(
            snapshot.error?.let { "刷新失败：$it" }
                ?: if (snapshot.updatedAtMs > 0) {
                    "更新于 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(snapshot.updatedAtMs))
                } else {
                    "点击刷新获取车况"
                },
            style = TextStyle(fontSize = 10.sp, color = Dim),
        )
    }
}

/** 小组件"刷新"按钮：入队一次后台刷新。 */
class RefreshAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: androidx.glance.action.ActionParameters,
    ) {
        StatusRefreshWorker.refreshNow(context)
        StatusWidget().update(context, glanceId)
    }
}

class StatusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatusWidget()
}
