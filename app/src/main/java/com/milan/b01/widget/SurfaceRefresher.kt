package com.milan.b01.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.milan.b01.tile.AcTileService
import com.milan.b01.tile.LockTileService
import com.milan.b01.tile.StatusTileService
import com.milan.b01.util.ignoreFailure

/**
 * 一次性刷新桌面小组件与三个快捷磁贴。
 *
 * 之前这段调用序列在 `StatusRefreshWorker`（成功分支、无车分支、失败分支）和
 * `LogoutUseCase` 里各抄了一份；清空本地缓存时漏了这一步，于是快照已经删掉、
 * 桌面小组件还挂着旧电量。收敛成一处，避免以后又只改一半。
 */
object SurfaceRefresher {

    suspend fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        ignoreFailure { ControlWidget().updateAll(appContext) }
        ignoreFailure { StatusTileService.refresh(appContext) }
        ignoreFailure { AcTileService.refresh(appContext) }
        ignoreFailure { LockTileService.refresh(appContext) }
    }
}
