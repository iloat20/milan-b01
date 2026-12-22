package com.milan.b01.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.milan.b01.R
import com.milan.b01.app.MainActivity
import com.milan.b01.data.StatusMirror
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.control.ControlFeedbackCopy
import com.milan.b01.ui.control.controlFeedback

/**
 * 门锁磁贴：已锁时点击拉起 App，由用户确认后解锁（敏感操作不在磁贴直接下发）；
 * 未锁时一键上锁；状态未知时只拉起 App。
 */
class LockTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    /**
     * 只有"上锁"允许一键下发；已上锁时点击只拉起 App，由用户确认后解锁。
     *
     * 解锁会把车暴露出来，所以不在磁贴直接下发（0.3.90 起就是这个行为）。
     * TileService 回调不能做网络请求，指令交给后台 Worker 执行。
     * 落库那一步在进程级作用域里发起——回调返回后进程可能被回收，
     * 跟着页面生命周期走的协程会被取消在半路。
     */
    override fun onClick() {
        super.onClick()
        // 一次点击只读一份快照：以前连读四次，既多几次磁盘读，也可能读到中间态。
        val snapshot = StatusMirror.peek(this)
        if (blockedByPending(snapshot) { render() }) return
        val locked = snapshot?.locked
        if (locked == null) {
            // 状态未知时不能猜方向：先让用户打开 App 看真实状态。
            openApp()
            return
        }
        if (locked) {
            // 解锁是敏感操作：磁贴不直接下发，拉起 App 由用户确认。
            openApp()
            return
        }
        // 只有“上锁”允许一键执行（失败/重复下发不会把车暴露在未锁状态）。
        val command = ControlCommands[CommandKey.Static.LOCK]
        // 先给即时反馈：真实写法以磁盘落库结果为准，下面 render 会校正（被忽略则回到真实状态）。
        showTransient(ControlFeedbackCopy.TILE_QUEUED)
        enqueueControl(this, command, "lock tile enqueue failed", { refresh(this) }) { render() }
    }

    /** 拉起 App；磁贴回调不能弹 Activity，必须用 TileService 的折叠入口。 */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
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

    /** "已排队"：Worker 还没被系统调度起来时的诚实文案。 */
    private fun showTransient(text: String) {
        qsTile?.let { tile ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = text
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
            val feedback = snapshot?.controlFeedback()?.takeIf { it.isTilePhase }
            tile.subtitle = ControlFeedbackCopy.tileSubtitle(feedback) ?: when {
                snapshot?.pendingLabel != null -> "${snapshot.pendingLabel}中…"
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
        fun refresh(context: Context) = requestTileListeningState(context, LockTileService::class.java)
    }
}
