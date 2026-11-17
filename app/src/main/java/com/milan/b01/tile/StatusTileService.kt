package com.milan.b01.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.milan.b01.R
import com.milan.b01.app.MainActivity
import com.milan.b01.data.StatusMirror
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 快捷设置磁贴：显示电量/续航，点一下打开 App。
 *
 * 数据来自 [StatusMirror]（同步镜像），不做任何网络请求——磁贴回调有严格的执行时间限制。
 */
class StatusTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(applicationContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                applicationContext,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val snapshot = StatusMirror.peek(this)
        tile.label = "MILAN"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_battery)
        tile.state = when {
            snapshot == null -> Tile.STATE_UNAVAILABLE
            snapshot.error != null -> Tile.STATE_INACTIVE
            snapshot.charging -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitleOf(snapshot)
        }
        tile.updateTile()
    }

    private fun subtitleOf(snapshot: com.milan.b01.data.StatusSnapshot?): String {
        if (snapshot == null) return "打开以同步"
        snapshot.error?.let { return "同步失败" }
        val parts = ArrayList<String>()
        snapshot.soc?.let { parts += "$it%" }
        snapshot.rangeKm?.let { parts += "$it km" }
        if (snapshot.charging) parts += "充电中"
        if (parts.isEmpty()) return "暂无数据"
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(snapshot.updatedAtMs))
        return parts.joinToString(" · ") + "  $time"
    }

    companion object {
        /** 让系统重新回调 onStartListening，从而重画磁贴。 */
        fun refresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, StatusTileService::class.java))
            }
        }
    }
}
