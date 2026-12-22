package com.milan.b01.tile

import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.milan.b01.R
import com.milan.b01.data.StatusMirror
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.control.ControlFeedbackCopy
import com.milan.b01.ui.control.controlFeedback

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
        // 一次点击只读一份快照，避免多次 prefs 读与中间态判断不一致。
        val snapshot = StatusMirror.peek(this)
        if (blockedByPending(snapshot) { render() }) return
        val acOn = snapshot?.acOn
        if (acOn == null) {
            // 状态未同步时不能猜成“关着”，否则第一次点击会误开空调。
            render()
            return
        }
        val command = ControlCommands[if (acOn) CommandKey.Static.AC_OFF else CommandKey.Static.AC_ON]
        // 立即给出"已排队"反馈，Worker 真正开始执行时才会变成"执行中"。
        showQueued()
        enqueueControl(this, command, "AC tile enqueue failed", { refresh(this) }) { render() }
    }

    private fun showQueued() {
        qsTile?.apply {
            label = "空调"
            // Tile.setSubtitle 是 API 29 才有的：minSdk 26 的设备上直接调用会崩，
            // 这里与 render() 一样做版本判断。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = ControlFeedbackCopy.TILE_QUEUED
            }
            // 只换文案，不翻转 active 态：当前空调是开、指令是“关空调”时，
            // 置 INACTIVE 会让用户误以为已经关了；真实状态等 Worker/遥测回来再校正。
            updateTile()
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val snapshot = StatusMirror.peek(this)
        tile.label = "空调"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_ac)
        val acOn = snapshot?.acOn == true
        tile.state = if (acOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val feedback = snapshot?.controlFeedback()?.takeIf { it.isTilePhase }
            tile.subtitle = ControlFeedbackCopy.tileSubtitle(feedback) ?: when {
                snapshot?.pendingLabel != null -> "${snapshot.pendingLabel}中…"
                snapshot == null -> "打开 App 同步"
                snapshot.error != null -> "同步失败"
                snapshot.acOn == null -> "状态未同步"
                acOn -> "已开启"
                else -> "已关闭"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun refresh(context: Context) = requestTileListeningState(context, AcTileService::class.java)
    }
}
