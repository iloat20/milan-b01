package com.milan.b01.app.di

import android.app.Application
import android.content.Context
import com.milan.b01.data.AuthRepository
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlStateStore
import com.milan.b01.data.ControlTelemetryConfirmationFactory
import com.milan.b01.data.DefaultAuthRepository
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.SettingsRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.VehicleCapabilityStore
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
import com.milan.b01.domain.ReconcileControlPhasesUseCase
import com.milan.b01.domain.ReplayPendingCommandsUseCase
import com.milan.b01.domain.SerialQueue
import com.milan.b01.domain.SurfaceEvent
import com.milan.b01.domain.SurfaceEventBus
import com.milan.b01.domain.SurfaceNotifier
import com.milan.b01.domain.SurfacePushThrottle
import com.milan.b01.notify.VehicleAlertNotifier
import com.milan.b01.security.ShumeiSecurityGateway
import com.milan.b01.widget.SurfaceRefresher
import com.milan.b01.widget.SurfaceRepaintCoordinator
import com.milan.b01.work.WorkManagerBackgroundTasks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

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
    /** 产品通知：只由成功车况刷新触发，按 VIN 去重。 */
    private val vehicleAlerts: VehicleAlertNotifier by lazy { VehicleAlertNotifier(application, settings) }
    val history: HistoryRepository by lazy { HistoryRepository(application) }
    /** 车辆能力/权限按账号 + VIN 缓存，供小组件/磁贴入队时同步读取。 */
    val vehicleCapabilities: VehicleCapabilityStore by lazy { VehicleCapabilityStore(application) }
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
        DefaultAuthRepository(
            session,
            ShumeiSecurityGateway(application),
            capabilityStore = vehicleCapabilities,
        )
    }

    /** 桌面镜像端口：UseCase 只表达相位，实现委托给 StatusMirror。 */
    val controlMirror: ControlMirror by lazy { StatusMirrorControlMirror(application) }

    val backgroundTasks: BackgroundTasks by lazy { WorkManagerBackgroundTasks(application) }

    /** 进程级协程作用域：协调器收集事件、启动对账，不依附于任何 Activity/Service。 */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 桌面重绘总线；所有控车/车况事件都从这里进协调器。 */
    private val surfaceEvents by lazy { SurfaceEventBus() }

    /** 控车准入队列：毫秒级，只包“查 + 插 + claim”。 */
    val admissionQueue: SerialQueue by lazy { SerialQueue("control-admission") }

    /** 控车发送队列：HTTP 与收尾一条一条走，弱网不挡下一次点击。 */
    val sendQueue: SerialQueue by lazy { SerialQueue("control-send") }

    /**
     * 桌面端口：状态提交自动进总线，协调器 150ms 防抖后统一重画。
     *
     * `ControlStateStore.commits` 是唯一的重绘信号源：任何镜像写入都以 commit 收尾，
     * 调用点不再需要“记得 publish”。总线仍保留给少量非相位事件（登出清缓存、
     * 静默结案、车况推送）作兜底，防抖会把重复事件合成一帧。
     */
    val surfaceNotifier: SurfaceNotifier by lazy {
        SurfaceRepaintCoordinator(
            events = surfaceEvents.events,
            scope = appScope,
            repaint = { SurfaceRefresher.refreshAll(application) },
        ).start()
        appScope.launch {
            ControlStateStore.commits.collect { commit ->
                surfaceEvents.publish(SurfaceEvent.Refresh("commit:${commit.cause}"))
            }
        }
        SurfaceEventNotifier(surfaceEvents)
    }

    /**
     * 进程启动即接通“写入 → 重画”。
     *
     * Worker 在后台跑完一条排队指令时没有页面碰 notifier；如果等到下一次点击才建立
     * 收集协程，小组件会停在“执行中”。这里在 Application 启动时拉一次，collector
     * 只有一个，代价是一条挂起的协程。
     */
    fun startSurfacePipeline() {
        surfaceNotifier
    }

    /** 从队列活动行反推镜像相位；车况刷新与进程启动共用。 */
    val reconcileControlPhases: ReconcileControlPhasesUseCase by lazy {
        ReconcileControlPhasesUseCase(controlMirror, controlQueue, session)
    }

    /** 数据页唯一入口。 */
    val refreshEnergyReport: RefreshEnergyReportUseCase by lazy {
        RefreshEnergyReportUseCase(session, history, vehicles)
    }

    /** 控车终态唯一实现：首页 inline 与 ControlWorker 共用。 */
    val controlCompletion: ControlCompletionUseCase by lazy {
        ControlCompletionUseCase(controlQueue, controlMirror, controlEvents)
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
            events = controlEvents,
            completion = controlCompletion,
            admissionQueue = admissionQueue,
            sendQueue = sendQueue,
            capabilities = vehicleCapabilities,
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
            alerts = vehicleAlerts,
            capabilities = vehicleCapabilities,
        )
    }

    /** 清空本地缓存：车况快照 + 本地采样历史。 */
    val clearCache: ClearCacheUseCase by lazy {
        ClearCacheUseCase(statusCache, history, surfaceNotifier)
    }

    /**
     * 车况刷新的进程级单飞。
     *
     * 首页、周期 Worker、控车 Worker、前台服务各持一个 [RefreshVehicleStatusUseCase]，
     * 但必须共用这一个去重器；否则四条路径只是“各自串行”，跨路径仍然并发，
     * 弱网下晚返回的旧帧会覆盖刚写入的新帧（小组件时间倒退/锁态回跳）。
     */
    private val statusDedupe by lazy { RefreshVehicleStatusUseCase.sharedDedupe() }

    /** 后台与小组件用的车况刷新：每次都推，窗口 0；UseCase 无状态，共享一个实例即可。 */
    val statusRefresh: RefreshVehicleStatusUseCase by lazy {
        createStatusRefresh(SurfacePushThrottle(minIntervalMs = 0L))
    }

    /**
     * 车况刷新入口。
     *
     * 节流窗口由调用方持有的 [SurfacePushThrottle] 决定：首页要 60 秒（30 秒一轮，
     * 没变化就不重建 RemoteViews），后台 Worker 每次都推。
     * 去重器则固定共用 [statusDedupe]，节流与单飞是两件事，不能一起按实例隔离。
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
            reconcileControlPhases,
            alerts = vehicleAlerts,
            capabilities = vehicleCapabilities,
            dedupe = statusDedupe,
        )

    /**
     * 停掉进程级后台收集器。
     *
     * 生产进程里 Application 不会变，因此永远走不到这里；Robolectric 每个用例会新建
     * Application，旧的 [appScope] 若不取消，会继续收集全局 [ControlStateStore.commits]，
     * 拿着上一个用例的 Context 去重建桌面，既污染测试也可能和 Robolectric 主线程互相等待。
     */
    private fun dispose() {
        appScope.cancel()
    }

    companion object {
        /**
         * 进程级单例。
         *
         * 以前每次 `of()` 都新建 [VehicleRepository]，它内部的 `refreshMutex/cachedRegion`
         * 就成了“每个调用方各有一把锁、各有一份区域缓存”：并发刷新并不互斥，A 车的区域
         * 还可能被 B 车复用。Repository 本身无状态，共享一个实例才是正确语义。
         *
         * 以 Application 实例为界：生产里 applicationContext 永远是同一个对象，行为不变；
         * 测试里换 Application 时先取消旧后台协程再重建，避免旧实例把新用例拖住。
         */
        @Volatile
        private var instance: AppUseCases? = null

        @Volatile
        private var instanceApplication: Application? = null

        fun of(context: Context): AppUseCases {
            val app = context.applicationContext as Application
            val current = instance
            if (current != null && instanceApplication === app) return current
            return synchronized(this) {
                val locked = instance
                if (locked != null && instanceApplication === app) {
                    locked
                } else {
                    // 旧实例只可能出现在测试/换 Application 的场景；先把它的收集器停掉。
                    locked?.dispose()
                    AppUseCases(app).also {
                        instance = it
                        instanceApplication = app
                    }
                }
            }
        }
    }
}
