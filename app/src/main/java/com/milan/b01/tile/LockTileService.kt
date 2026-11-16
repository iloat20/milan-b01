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

/**
 * 门锁磁贴：只展示状态，点击拉起 App 由用户确认后再下发（解锁属于敏感操作）。
 */
class LockTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(applicationContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    applicationContext,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val snapshot = StatusMirror.peek(this)
        tile.label = "门锁"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_launcher_foreground)
        val locked = snapshot?.locked
        tile.state = when (locked) {
            true -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                snapshot == null -> "打开 App 同步"
                snapshot.error != null -> "同步失败"
                locked == true -> "已上锁"
                locked == false -> "未上锁"
                else -> "状态未知"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun refresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, LockTileService::class.java))
            }
        }
    }
}
