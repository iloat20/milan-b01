package com.milan.b01.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.milan.b01.tile.AcTileService
import com.milan.b01.tile.LockTileService
import com.milan.b01.tile.StatusTileService
import com.milan.b01.util.ignoreFailure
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
        ignoreFailure { ControlWidget().updateAll(appContext) }
        // 4×4 面板也是同一份快照的视图，漏掉它就会留下"App 里已经更新、桌面那块还是旧值"。
        ignoreFailure { ControlWidgetLarge().updateAll(appContext) }
        ignoreFailure { StatusTileService.refresh(appContext) }
        ignoreFailure { AcTileService.refresh(appContext) }
        ignoreFailure { LockTileService.refresh(appContext) }
    }
}
