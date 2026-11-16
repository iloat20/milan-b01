package com.milan.b01.tile

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.milan.b01.R
import com.milan.b01.data.StatusMirror
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.work.ControlWorker

/**
 * 空调磁贴：点击直接在后台下发开/关空调，不在磁贴里做敏感操作（解锁走 App）。
 */
class AcTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val acOn = StatusMirror.peek(this)?.acOn ?: false
        val command = ControlCommands.byLabel(if (acOn) "关空调" else "开空调") ?: return
        ControlWorker.enqueue(applicationContext, command)
        // 立即给出"处理中"反馈，真实状态等后台刷新回来再覆盖。
        qsTile?.apply {
            label = "空调"
            subtitle = if (acOn) "关闭中…" else "开启中…"
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val snapshot = StatusMirror.peek(this)
        tile.label = "空调"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_launcher_foreground)
        val acOn = snapshot?.acOn == true
        tile.state = if (acOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                snapshot == null -> "打开 App 同步"
                snapshot.error != null -> "同步失败"
                acOn -> "已开启"
                else -> "已关闭"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun refresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, AcTileService::class.java))
            }
        }
    }
}
