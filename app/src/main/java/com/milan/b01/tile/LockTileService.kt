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
 * 门锁磁贴：只展示状态，点击拉起 App 由用户确认后再下发（解锁属于敏感操作）。
 */
class LockTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    /**
     * 单一使用者，点一下就切换门锁：当前已上锁则解锁，否则上锁。
     *
     * TileService 回调不能做网络请求，指令交给 [ControlWorker] 执行。
     */
    override fun onClick() {
        super.onClick()
        val locked = StatusMirror.peek(this)?.locked == true
        val command = ControlCommands.byLabel(if (locked) "解锁" else "上锁") ?: return
        ControlWorker.enqueue(this, command)
        qsTile?.let { tile ->
            tile.state = if (locked) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = if (locked) "解锁中…" else "上锁中…"
            }
            tile.updateTile()
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val snapshot = StatusMirror.peek(this)
        tile.label = "门锁"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_lock)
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
