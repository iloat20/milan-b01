package com.milan.b01.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.milan.b01.tile.AcTileService
import com.milan.b01.tile.LockTileService
import com.milan.b01.tile.StatusTileService
import com.milan.b01.util.retryOnFailure
import kotlinx.coroutines.delay

/**
 * 一次性刷新桌面小组件与三个快捷磁贴。
 *
 * 之前这段调用序列在 `StatusRefreshWorker`（成功分支、无车分支、失败分支）和
 * `LogoutUseCase` 里各抄了一份；清空本地缓存时漏了这一步，于是快照已经删掉、
 * 桌面小组件还挂着旧电量。收敛成一处，避免以后又只改一半。
 */
object SurfaceRefresher {

    /**
     * 全量重画桌面：4×2 控车小组件 + 三个快捷磁贴。
     *
     * [secondPassDelayMs] 只在“系统刚把桌面重新绑回来”的时刻用（开机、覆盖安装）：
     * 启动器先恢复上一次的 RemoteViews，再发 APPWIDGET_UPDATE；第一遍重画可能落在它恢复之前，
     * 隔一会儿再画一次，避免桌面把旧版本那排动作一直挂到下一次车况刷新才换掉。
     */
    suspend fun refreshAll(context: Context, secondPassDelayMs: Long = 0L) {
        val appContext = context.applicationContext
        render(appContext)
        if (secondPassDelayMs > 0L) {
            delay(secondPassDelayMs)
            render(appContext)
        }
    }

    /** 单遍重画；每一步都独立兜底，不能因为小组件失败就漏掉磁贴。 */
    private suspend fun render(appContext: Context) {
        // 不再先查 getAppWidgetIds 再决定画不画：某些启动器/多用户绑定下这个查询会
        // 返回空，而组件其实就在桌面上，结果所有主动推送都被静默跳过，表现为
        // “首页已经解锁，小组件还停在已上锁”。无实例时 updateAll 本身很快返回，
        // 这点开销远小于漏掉唯一一次状态更新。
        step("control") { ControlWidget().updateAll(appContext) }
        step("status-tile") { StatusTileService.refresh(appContext) }
        step("ac-tile") { AcTileService.refresh(appContext) }
        step("lock-tile") { LockTileService.refresh(appContext) }
    }

    /**
     * 单个桌面入口重画；失败不阻断其它入口，但要留一条日志。
     *
     * 这里以前是纯 ignoreFailure：Glance 在后台上下文抛异常（组件被移除、启动器没响应）
     * 时桌面会停在上一相位，而调用方以为"已经画过了"，最难查的就是这种静默漏帧。
     *
     * 现在多给一次机会：`updateAll` 在“启动器刚被系统拉起、还没把 widget 绑回来”的瞬间
     * 抛异常是已知的瞬态行为，250ms 后重试一次通常就过；两次都失败才记日志。
     */
    private suspend fun step(name: String, block: suspend () -> Unit) {
        retryOnFailure(
            attempts = REPAINT_ATTEMPTS,
            delayMs = REPAINT_RETRY_DELAY_MS,
            onFailure = { attempt, e ->
                Log.w("Milan", "surface repaint failed: $name (attempt $attempt)", e)
            },
            block = block,
        )
    }

    private const val REPAINT_ATTEMPTS = 2
    private const val REPAINT_RETRY_DELAY_MS = 250L
}
