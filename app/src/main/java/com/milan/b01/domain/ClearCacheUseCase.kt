package com.milan.b01.domain

import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.TripHistoryRepository
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 清空本地缓存：车况快照 + 历史采样 + 本机行程。
 *
 * 以前这段逻辑直接写在 `ProfileScreen` 的点击回调里，UI 同时知道 SharedPreferences、
 * Room、TripHistory 和 SurfaceRefresher。现在由 UseCase 统一做磁盘 IO 与桌面刷新，
 * 页面只表达“清空缓存”这一件事。
 */
class ClearCacheUseCase(
    private val statusCache: StatusCache,
    private val history: HistoryRepository,
    private val tripHistory: TripHistoryRepository,
    private val surfaceNotifier: SurfaceNotifier,
) {

    suspend fun execute() {
        // 两个都是磁盘操作（SharedPreferences 首次加载 + Room DELETE），放主线程会卡顿。
        withContext(Dispatchers.IO) {
            ignoreFailure { statusCache.clear() }
            ignoreFailure { history.clear() }
            ignoreFailure { tripHistory.clear() }
        }
        // 快照删掉后小组件/磁贴还挂着旧电量，立刻刷一次让它们显示「未同步」。
        surfaceNotifier.refresh()
    }
}
