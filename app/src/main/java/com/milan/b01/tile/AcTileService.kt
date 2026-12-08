package com.milan.b01.tile

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.milan.b01.R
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
        // 上一条指令还在等裁决：可能已经下发过，再点一次就是下发两遍。
        if (snapshot?.uncertainLabel != null) {
            render()
            return
        }
        // 已发出、车辆没确认：可能已经执行，再点一次就是下发两遍。
        if (snapshot?.verification?.phase == VerificationPhase.WAITING) {
            render()
            return
        }
        if ((snapshot?.verificationExtraCount ?: 0) > 0) {
            render()
            return
        }
        val acOn = snapshot?.acOn
        if (acOn == null) {
            // 状态未同步时不能猜成“关着”，否则第一次点击会误开空调。
            render()
            return
        }
        val command = ControlCommands[if (acOn) CommandKey.Static.AC_OFF else CommandKey.Static.AC_ON]
        // 立即给出"已排队"反馈，Worker 真正开始执行时才会变成"执行中"。
        showQueued()
        AppScopes.main.launch {
            try {
                // 去重、落库、入队都在 UseCase 里：与小组件、首页共用同一条规则。
                val decision = AppUseCases.of(this@AcTileService).executeControl.enqueue(command)
                if (decision is ControlDecision.Accepted) {
                    // 磁贴同样是背景入口：入队后立刻起一次短时前台服务跑掉，别让状态停在"已排队"。
                    ControlRunService.start(this@AcTileService, decision.pendingId, command.label)
                    refresh(this@AcTileService)
                    // requestListeningState 是异步的，先同步重画一帧，磁贴立即显示"执行中"。
                    render()
                } else {
                    render()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Room/WorkManager 失败不能升级成进程崩溃；把磁贴恢复成真实快照。
                Log.e("Milan", "AC tile enqueue failed", e)
                render()
            }
        }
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
        fun refresh(context: Context) {
            ignoreFailure {
                requestListeningState(context, ComponentName(context, AcTileService::class.java))
            }
        }
    }
}
