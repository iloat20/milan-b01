package com.milan.b01.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.milan.b01.R
import com.milan.b01.app.MainActivity
import com.milan.b01.app.ControlRunService
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.ControlDecision
import com.milan.b01.util.AppScopes
import com.milan.b01.util.ignoreFailure
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.VerificationPhase
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.control.ControlFeedbackCopy
import com.milan.b01.ui.control.controlFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
     * TileService 回调不能做网络请求，指令交给 [ControlWorker] 执行。
     * 落库那一步是磁盘写，因此放到进程级作用域（[AppScopes]）里——回调返回后进程可能被回收，
     * 跟着页面生命周期走的协程会被取消在半路。
     */
    override fun onClick() {
        super.onClick()
        // 一次点击只读一份快照：以前连读四次，既多几次磁盘读，也可能读到中间态。
        val snapshot = StatusMirror.peek(this)
        // 上一条指令还在等裁决：这条可能已经下发成功，再点一次就是下发两遍。
        if (snapshot?.uncertainLabel != null) {
            render()
            return
        }
        // 已发出、车辆没确认：可能已经执行，再点一次就是下发两遍。
        if (snapshot?.verification?.phase == VerificationPhase.WAITING) {
            render()
            return
        }
        // 还有未展示的待确认指令：同样不能下发。
        if ((snapshot?.verificationExtraCount ?: 0) > 0) {
            render()
            return
        }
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
        AppScopes.main.launch {
            try {
                // 去重、落库、入队都在 UseCase 里：与小组件、首页共用同一条规则。
                val decision = AppUseCases.of(this@LockTileService).executeControl.enqueue(command)
                if (decision is ControlDecision.Accepted) {
                    // 背景入口：入队后立刻起一次短时前台服务跑掉，别让磁贴停在"已排队"。
                    ControlRunService.start(this@LockTileService, decision.pendingId, command.label)
                    refresh(this@LockTileService)
                    // requestListeningState 是异步的，先同步重画一帧，磁贴立刻变成"上锁中…"。
                    render()
                } else {
                    // 被忽略（已有指令在途/未登录）：撤掉刚才的乐观文案。
                    render()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Milan", "lock tile enqueue failed", e)
                render()
            }
        }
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
        fun refresh(context: Context) {
            ignoreFailure {
                requestListeningState(context, ComponentName(context, LockTileService::class.java))
            }
        }
    }
}
