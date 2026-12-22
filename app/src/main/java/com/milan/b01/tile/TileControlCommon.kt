package com.milan.b01.tile

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import android.util.Log
import com.milan.b01.app.ControlRunService
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.VerificationPhase
import com.milan.b01.domain.ControlDecision
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.util.AppScopes
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 控车磁贴共用脚手架：三闸口拦截与入队兜底。
 *
 * 各磁贴保留自己的 render/transient 展示与分支判断；这里只抽两份磁贴逐行一致的部分。
 */

/**
 * 三闸口拦截：在途待裁决 / 已发出待确认 / 未展示队列任一命中即拦截，
 * 先调 [onBlocked] 重画一帧，再返回 true 让调用方直接返回。
 */
internal fun blockedByPending(snapshot: StatusSnapshot?, onBlocked: () -> Unit): Boolean {
    if (snapshot?.uncertainLabel != null) {
        onBlocked()
        return true
    }
    if (snapshot?.verification?.phase == VerificationPhase.WAITING) {
        onBlocked()
        return true
    }
    if ((snapshot?.verificationExtraCount ?: 0) > 0) {
        onBlocked()
        return true
    }
    return false
}

/**
 * 入队 + 前台服务拉起 + 重画；异常兜底与两份磁贴一致：
 * [CancellationException] 原样抛出，其余失败记日志后由 [render] 恢复真实快照。
 */
internal fun enqueueControl(
    context: Context,
    command: ControlCommand,
    logMessage: String,
    refresh: () -> Unit,
    render: () -> Unit,
) {
    AppScopes.main.launch {
        try {
            val decision = AppUseCases.of(context).executeControl.enqueue(command)
            if (decision is ControlDecision.Accepted) {
                ControlRunService.start(context, decision.pendingId, command.label)
                refresh()
                render()
            } else {
                render()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Milan", logMessage, e)
            render()
        }
    }
}

/** 让系统重新回调 onStartListening，从而重画磁贴。 */
internal fun requestTileListeningState(context: Context, service: Class<out TileService>) {
    ignoreFailure {
        TileService.requestListeningState(context, ComponentName(context, service))
    }
}
