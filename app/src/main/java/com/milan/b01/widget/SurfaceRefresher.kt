package com.milan.b01.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.milan.b01.tile.AcTileService
import com.milan.b01.tile.LockTileService
import com.milan.b01.tile.StatusTileService
import kotlinx.coroutines.CancellationException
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
        // 桌面没有控件实例时 updateAll 只会白建一遍 RemoteViews；Robolectric 也没有
        // AppWidget 宿主，这一步会去摸 system service，和测试线程的 reset 互相等待。
        if (hasControlWidget(appContext)) {
            step("control") { ControlWidget().updateAll(appContext) }
        }
        step("status-tile") { StatusTileService.refresh(appContext) }
        step("ac-tile") { AcTileService.refresh(appContext) }
        step("lock-tile") { LockTileService.refresh(appContext) }
    }

    /**
     * 桌面上是否还有本应用的小组件实例。
     *
     * 查询失败时按“有”处理：宁可多画一遍，也不要因为系统服务偶发异常让桌面停在旧状态。
     */
    private fun hasControlWidget(context: Context): Boolean = runCatching {
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, ControlWidgetReceiver::class.java))
            .isNotEmpty()
    }.getOrDefault(true)

    /**
     * 单个桌面入口重画；失败不阻断其它入口，但要留一条日志。
     *
     * 这里以前是纯 ignoreFailure：Glance 在后台上下文抛异常（组件被移除、启动器没响应）
     * 时桌面会停在上一相位，而调用方以为"已经画过了"，最难查的就是这种静默漏帧。
     */
    private suspend fun step(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Milan", "surface repaint failed: $name", e)
        }
    }
}
