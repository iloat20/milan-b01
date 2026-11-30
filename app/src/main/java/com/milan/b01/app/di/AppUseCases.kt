package com.milan.b01.app.di

import android.app.Application
import android.content.Context
import com.milan.b01.data.AuthRepository
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlTelemetryConfirmationFactory
import com.milan.b01.data.DefaultAuthRepository
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.SettingsRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.VehicleRepository
import com.milan.b01.domain.AdjudicateUncertainCommandsUseCase
import com.milan.b01.domain.AdjudicatedTelemetryConfirmation
import com.milan.b01.domain.BackgroundTasks
import com.milan.b01.domain.ClearCacheUseCase
import com.milan.b01.domain.ControlCompletionUseCase
import com.milan.b01.domain.ControlMirror
import com.milan.b01.domain.ExecuteControlCommandUseCase
import com.milan.b01.domain.LogoutUseCase
import com.milan.b01.domain.RefreshEnergyReportUseCase
import com.milan.b01.domain.RefreshVehicleStatusUseCase
import com.milan.b01.domain.ReplayPendingCommandsUseCase
import com.milan.b01.domain.SurfaceNotifier
import com.milan.b01.domain.SurfacePushThrottle
import com.milan.b01.security.ShumeiSecurityGateway
import com.milan.b01.widget.SurfaceRefresher
import com.milan.b01.work.WorkManagerBackgroundTasks

/**
 * 应用组合根（手写工厂，不引入 Hilt）。
 *
 * 放在 `app.di` 而不是 `domain`：它持有 [Application]、装配 Repository 与
 * WorkManager/Glance 实现，是“外层如何接起来”的知识；`domain` 只保留
 * UseCase 和端口接口，不再反向 import `widget`/`work`。
 *
 * 进程级实例只持有 Application，不持有 Activity/Service，避免静态单例泄漏页面上下文。
 * Repository 全部 `by lazy`：Worker 一次只用一个 UseCase，没必要把 Room、DataStore 都建一遍。
 */
class AppUseCases private constructor(private val application: Application) {

    val session: SessionRepository by lazy { SessionRepository(application) }
    val settings: SettingsRepository by lazy { SettingsRepository(application) }
    val history: HistoryRepository by lazy { HistoryRepository(application) }
    val vehicles: VehicleRepository by lazy {
        VehicleRepository(
            session = session,
            telemetryFactory = ControlTelemetryConfirmationFactory { loadStatus, budgetMs ->
                AdjudicatedTelemetryConfirmation(loadStatus, budgetMs)
            },
        )
    }

    val statusCache: StatusCache by lazy { StatusCache(application) }
    val opPassword: OpPasswordStore by lazy { OpPasswordStore(application) }
    val controlQueue: ControlQueue by lazy { ControlQueue(application) }
    val controlEvents: ControlEventStore by lazy { ControlEventStore(application) }

    /** 登录链路唯一入口：协议、数美 SDK、会话落盘都在仓储实现层。 */
    val auth: AuthRepository by lazy {
        DefaultAuthRepository(session, ShumeiSecurityGateway(application))
    }

    /** 桌面镜像端口：UseCase 只表达相位，实现委托给 StatusMirror。 */
    val controlMirror: ControlMirror by lazy { StatusMirrorControlMirror(application) }

    val backgroundTasks: BackgroundTasks by lazy { WorkManagerBackgroundTasks(application) }

    val surfaceNotifier: SurfaceNotifier by lazy {
        SurfaceNotifier { SurfaceRefresher.refreshAll(application) }
    }

    /** 数据页唯一入口。 */
    val refreshEnergyReport: RefreshEnergyReportUseCase by lazy {
        RefreshEnergyReportUseCase(session, history, vehicles)
    }

    /** 控车终态唯一实现：首页 inline 与 ControlWorker 共用。 */
    val controlCompletion: ControlCompletionUseCase by lazy {
        ControlCompletionUseCase(controlQueue, controlMirror, controlEvents, surfaceNotifier)
    }

    /** 控车唯一入口（首页 / 小组件 / 磁贴共用）。 */
    val executeControl: ExecuteControlCommandUseCase by lazy {
        ExecuteControlCommandUseCase(
            controlMirror,
            session,
            vehicles,
            opPassword,
            controlQueue,
            backgroundTasks,
            surfaceNotifier,
            events = controlEvents,
            completion = controlCompletion,
        )
    }

    /** 补发“已排队但没跑起来”的指令：回前台与后台刷新时各调一次。 */
    val replayPendingCommands: ReplayPendingCommandsUseCase by lazy {
        ReplayPendingCommandsUseCase(controlMirror, session, controlQueue, backgroundTasks, surfaceNotifier)
    }

    /** 用新鲜车况裁决“发了但不知道结果”的指令：由车况刷新链路统一调用。 */
    val adjudicateUncertainCommands: AdjudicateUncertainCommandsUseCase by lazy {
        AdjudicateUncertainCommandsUseCase(controlMirror, controlQueue, events = controlEvents, session = session)
    }

    /** 退出登录的完整清理；UI 只调用它，不碰 Repository、WorkManager。 */
    val logout: LogoutUseCase by lazy {
        LogoutUseCase(
            session,
            opPassword,
            history,
            controlQueue,
            statusCache,
            backgroundTasks,
            surfaceNotifier,
        )
    }

    /** 清空本地缓存：车况快照 + 本地采样历史。 */
    val clearCache: ClearCacheUseCase by lazy {
        ClearCacheUseCase(statusCache, history, surfaceNotifier)
    }

    /** 后台与小组件用的车况刷新：每次都推，窗口 0；UseCase 无状态，共享一个实例即可。 */
    val statusRefresh: RefreshVehicleStatusUseCase by lazy {
        createStatusRefresh(SurfacePushThrottle(minIntervalMs = 0L))
    }

    /**
     * 车况刷新入口。
     *
     * 节流窗口由调用方持有的 [SurfacePushThrottle] 决定：首页要 60 秒（30 秒一轮，
     * 没变化就不重建 RemoteViews），后台 Worker 每次都推。
     * UseCase 本身已无状态，不再需要"每次返回新实例"来隔离节流。
     */
    fun createStatusRefresh(throttle: SurfacePushThrottle): RefreshVehicleStatusUseCase =
        RefreshVehicleStatusUseCase(
            controlMirror,
            session,
            vehicles,
            statusCache,
            history,
            adjudicateUncertainCommands,
            surfaceNotifier,
            throttle,
        )

    companion object {
        /**
         * 进程级单例。
         *
         * 以前每次 `of()` 都新建 [VehicleRepository]，它内部的 `refreshMutex/cachedRegion`
         * 就成了“每个调用方各有一把锁、各有一份区域缓存”：并发刷新并不互斥，A 车的区域
         * 还可能被 B 车复用。Repository 本身无状态，共享一个实例才是正确语义。
         */
        @Volatile
        private var instance: AppUseCases? = null

        fun of(context: Context): AppUseCases {
            val app = context.applicationContext as Application
            return instance ?: synchronized(this) {
                instance ?: AppUseCases(app).also { instance = it }
            }
        }
    }
}
