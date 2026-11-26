package com.milan.b01.domain

import com.milan.b01.data.ControlQueue
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.TripHistoryRepository
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 退出登录的完整清理。
 *
 * 顺序：先停后台任务 → 再清敏感数据 → 最后清会话（会话一没，所有需要登录的路径自然失效）。
 * 依赖全部从 [com.milan.b01.app.di.AppUseCases] 注入，UseCase 不再自己 `AppUseCases.of()`，
 * 也不会在 data 包里反向依赖 domain。
 */
class LogoutUseCase(
    private val session: SessionRepository,
    private val opPassword: OpPasswordStore,
    private val history: HistoryRepository,
    private val tripHistory: TripHistoryRepository,
    private val queue: ControlQueue,
    private val statusCache: StatusCache,
    private val backgroundTasks: BackgroundTasks,
    private val surfaceNotifier: SurfaceNotifier,
) {

    suspend fun execute() {
        backgroundTasks.cancelStatusRefresh()
        // 先撤控车 Work，再清队列：只清表不撤 Work 的话，已经排队的 Worker 仍可能启动，
        // 拿旧账号的密码去发一条已从表里删掉的指令。
        backgroundTasks.cancelAllControl()
        withContext(Dispatchers.IO) {
            ignoreFailure { opPassword.clear() }
            ignoreFailure { history.clear() }
            ignoreFailure { tripHistory.clear() }
            // 队列里可能还躺着“未下发”的指令；换账号后补发旧账号的控车指令是危险的。
            ignoreFailure { queue.clear() }
            // SharedPreferences 首次 getSharedPreferences 会读磁盘，不能在主线程做。
            ignoreFailure { statusCache.clear() }
        }
        ignoreFailure { session.clear() }
        surfaceNotifier.refresh()
    }

    companion object {
        /** 清理范围文案，给确认弹窗复用，避免界面和实现说法不一致。 */
        const val SCOPE_DESCRIPTION =
            "将退出当前账号，并清除本机保存的操作密码、车况快照、充电历史、历史采样与待下发指令，" +
                "同时停止后台刷新。车辆参数（电池容量、电价）与界面设置会保留。"
    }
}
