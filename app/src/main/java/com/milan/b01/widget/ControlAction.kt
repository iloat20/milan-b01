package com.milan.b01.widget

import android.content.Context
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import com.milan.b01.app.ControlRunService
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.ControlDecision
import com.milan.b01.domain.ExecuteControlCommandUseCase
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.work.ControlWorker
import kotlinx.coroutines.CancellationException

/**
 * 小组件按钮：先去重（同一条指令在途就忽略），再由 [ExecuteControlCommandUseCase] 标记"执行中"并入队，
 * 点完立刻有反馈；具体结果由 [ControlWorker] 收尾后刷新小组件。
 */
class ControlAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val label = parameters[KEY_COMMAND] ?: return
        val command = ControlCommands.byLabel(label) ?: return
        val decision = try {
            AppUseCases.of(context).executeControl.enqueue(command)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 入队可能在写相位/落库之后才抛（WorkManager 异常等）；下面仍然要画桌面，
            // 让用户看到真正落下的“已排队/已翻面”，而不是一帧都不动。
            Log.e("Milan", "widget enqueue failed", e)
            null
        }
        if (decision is ControlDecision.Accepted) {
            // 顺序很重要：先把指令发出去，再画桌面。
            // 以前是先 updateAll 再起服务，一次 Glance 重绘（100–300ms）被白白加在
            // 每一次控车的前面——桌面等得越久，车动得越晚。重绘读的是落库后的状态，
            // 放到后面不会画错，只是把"按下按钮 → 开始下发"之间的延迟砍掉。
            // 前台服务只 claim 这行，不会和 Worker 下发两遍。
            try {
                ControlRunService.start(context, decision.pendingId, command.label)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // FGS 受限/权限被撤：落库与 Work 都还在，不能因为服务起不来就让桌面停在旧帧。
                Log.e("Milan", "control run service failed", e)
            }
        }
        // 无论接下、被忽略还是中途抛异常，都必须让桌面露出真实相位。
        // Accepted 路径在 enqueue 里写镜像，ControlStateStore 提交后由协调器统一重画；
        // 只有“没有真正入队”时才在这里直接重画，避免同一次点击重建两遍 RemoteViews。
        if (decision !is ControlDecision.Accepted) {
            try {
                ControlWidget().updateAll(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Glance 回调不同版本兜异常行为不一致；这里保住进程，桌面保留上一帧快照。
                Log.e("Milan", "widget repaint failed", e)
            }
        }
    }
}
