package com.milan.b01.work

import android.content.Context
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.data.SettingsRepository
import com.milan.b01.domain.VehicleStatusResult
import com.milan.b01.util.ignoreFailure
import com.milan.b01.widget.SurfaceRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * 后台车况刷新。
 *
 * 这里只做"什么时候跑、失败要不要重试"，取数/写镜像/刷小组件全部交给
 * [com.milan.b01.domain.RefreshVehicleStatusUseCase]——与首页轮询、小组件刷新是同一条路径。
 * 若会话过期或网络失败，只记录错误文案，不做交互式登录。
 */
class StatusRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val useCases = AppUseCases.of(applicationContext)
        // 先补发"已排队但没跑起来"的控车指令：这一步不需要网络，也不该被车况取数失败挡住。
        ignoreFailure { useCases.replayPendingCommands.execute() }
        val failure = when (
            val result = useCases.statusRefresh.execute()
        ) {
            VehicleStatusResult.NotLoggedIn,
            is VehicleStatusResult.NoVehicle,
            is VehicleStatusResult.Loaded,
            -> null

            is VehicleStatusResult.Failed -> result.message
        }
        // 失败不自动重试超过两次：手机长期离线时，重试只会更耗电，下拉刷新与下次周期会补上。
        // 先把桌面画一遍再返回：镜像写入 → commit → 总线 → 协调器 150ms 防抖 → Glance
        // 这条链路是进程内异步的，`doWork` 一返回进程随时可被回收，那一帧就丢了——
        // 表现是“镜像已经新了，桌面还停在上一次车况，要等下一次推送才恢复”。
        // 在 Worker 生命周期里补一帧，后台刷新就一定落到桌面上。
        ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }
        return if (failure != null && runAttemptCount < 2) Result.retry() else Result.success()
    }

    companion object {
        private const val PERIODIC_NAME = "milan_status_periodic"
        private const val ONCE_NAME = "milan_status_once"

        /**
         * 调度用的进程级作用域。
         *
         * 用 `SupervisorJob` 而非裸 `CoroutineScope(Dispatchers.Default)`：这是系统回调（设置开关、退出登录）
         * 触发的一次性调度，一个失败不该让后续调度全部失效；异常本身由 [ignoreFailure] 就地吞掉。
         */
        private val scheduleScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * 进程启动时只补缺：WorkManager 里已有同名周期 Work 就保留，不再每进程起一次
         * `UPDATE`。设置变更仍走 [applySchedule]，那里才需要替换周期/约束。
         * 升级后首次启动例外：周期请求规格（本轮新增网络约束）变了，必须 `UPDATE` 一次，
         * 否则 `KEEP` 会把旧规格一直留在 WorkManager 里。
         */
        fun schedulePeriodic(context: Context) =
            enqueuePeriodic(context, ExistingPeriodicWorkPolicy.KEEP)

        /** 按设置重新应用后台刷新计划；关闭时取消调度。 */
        fun applySchedule(context: Context) =
            enqueuePeriodic(context, ExistingPeriodicWorkPolicy.UPDATE)

        private fun enqueuePeriodic(context: Context, policy: ExistingPeriodicWorkPolicy) {
            // 这里必须自己兜异常：以前是裸 `CoroutineScope(Dispatchers.Default).launch`，
            // WorkManager 未初始化（或 DataStore 读失败）抛出的 IllegalStateException 没人接，
            // 会走默认异常处理器直接把进程带崩——一次设置页的开关就足以闪退。
            scheduleScope.launch {
                ignoreFailure {
                    val workManager = WorkManager.getInstance(context)
                    // 未登录的冷启动不应重新排一条每 15–60 分钟空跑一次的周期任务。
                    // 会话读取失败（isFailure）保持旧的保守行为，不能因为一次 I/O 异常把后台刷新停掉。
                    val hasSession = try {
                        AppUseCases.of(context).session.snapshot() != null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (!StatusRefreshSchedule.shouldEnqueue(hasSession)) {
                        workManager.cancelUniqueWork(PERIODIC_NAME)
                        return@launch
                    }
                    val settings = SettingsRepository(context).snapshot()
                    if (!settings.backgroundEnabled) {
                        workManager.cancelUniqueWork(PERIODIC_NAME)
                        return@launch
                    }
                    val minutes = settings.backgroundMinutes.coerceIn(15, 60).toLong()
                    val request =
                        PeriodicWorkRequestBuilder<StatusRefreshWorker>(minutes, TimeUnit.MINUTES)
                            .setConstraints(StatusRefreshSchedule.periodicConstraints())
                            .build()
                    workManager.enqueueUniquePeriodicWork(
                        PERIODIC_NAME,
                        StatusRefreshSchedule.effectivePolicy(
                            requested = policy,
                            storedSpecVersion = StatusRefreshSchedule.storedSpecVersion(context),
                        ),
                        request,
                    )
                    StatusRefreshSchedule.markSpecVersion(context)
                }
            }
        }

        /** 立即刷新一次（小组件按钮、应用内下拉刷新后调用）。 */
        fun refreshNow(context: Context) {
            enqueueOnce(context, delayMs = 0L)
        }

        /**
         * 控车收口后的补拉：等车端遥测跟上再取一次。
         *
         * 与 [refreshNow] 共用 `milan_status_once` 这条唯一链：同时有手动刷新在跑时，
         * 这次补拉排在它后面，不会把正在执行的控车补发/裁决当场取消。
         */
        fun refreshSoon(context: Context, delayMs: Long) {
            if (delayMs <= 0L) return refreshNow(context)
            enqueueOnce(context, delayMs = delayMs)
        }

        private fun enqueueOnce(context: Context, delayMs: Long) {
            // 与 applySchedule 同理：WorkManager 未初始化时 getInstance 会抛异常，
            // 不能让一次“立即刷新”点击把进程带崩。
            ignoreFailure {
                val request = OneTimeWorkRequestBuilder<StatusRefreshWorker>()
                    // 手动刷新只挡离线：低电量时用户主动点刷新仍然必须立刻跑，
                    // 周期任务的 batteryNotLow 约束不能带到这里（否则点击后毫无反应）。
                    .setConstraints(StatusRefreshSchedule.manualConstraints())
                    .apply {
                        if (delayMs > 0L) setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                    }
                    .build()
                WorkManager.getInstance(context).enqueueUniqueWork(
                    ONCE_NAME,
                    // 不能用 REPLACE：正在跑的那次可能正执行控车补发/裁决，替换会把它当场取消，
                    // 留下一条“不知道发没发”的队列行。APPEND_OR_REPLACE 让新刷新排在它之后。
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    request,
                )
            }
        }

        /** 停止全部后台刷新（退出登录时调用，避免没有会话还在空跑耗电）。 */
        fun cancelAll(context: Context) {
            // 登出清理不能被 WorkManager 初始化失败打断，否则会话与密码都清不掉。
            ignoreFailure {
                WorkManager.getInstance(context).apply {
                    cancelUniqueWork(PERIODIC_NAME)
                    cancelUniqueWork(ONCE_NAME)
                }
            }
        }
    }
}

/**
 * 周期刷新的调度判定与请求约束。
 *
 * 独立成纯对象，防止“未登录不排任务 / 读取失败保持旧行为 / 离线不唤醒”这三条规则
 * 再被埋在协程和 WorkManager 调用里，测试只能靠集成环境猜。
 */
internal object StatusRefreshSchedule {

    /** 周期请求规格版本。约束/周期语义再变时必须 +1，启动时才会把旧 Work 更新一次。 */
    const val SPEC_VERSION = 3
    private const val PREFS_NAME = "status_refresh_schedule"
    private const val KEY_SPEC_VERSION = "spec_version"

    /**
     * `null` 表示会话读取失败，状态未知；此时保持 0.3.72 的保守行为，照常尝试调度。
     * 只有明确读到“没有会话”才跳过，避免 DataStore 一次临时 I/O 失败把后台刷新关死。
     */
    fun shouldEnqueue(hasSession: Boolean?): Boolean = hasSession != false

    /**
     * 启动路径请求 `KEEP`；若设备上还是旧规格（0.3.72 及更早），改走一次 `UPDATE`。
     * 否则新增的网络约束只会写进新请求，已有的旧周期 Work 永远不会被替换。
     */
    fun effectivePolicy(
        requested: ExistingPeriodicWorkPolicy,
        storedSpecVersion: Int,
    ): ExistingPeriodicWorkPolicy =
        if (requested == ExistingPeriodicWorkPolicy.KEEP && storedSpecVersion != SPEC_VERSION) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            requested
        }

    fun storedSpecVersion(context: Context): Int =
        prefs(context).getInt(KEY_SPEC_VERSION, 0)

    /** 只在 enqueue 成功后写；写失败最多导致下次启动再 UPDATE 一次，不会漏调度。 */
    fun markSpecVersion(context: Context) {
        prefs(context).edit { putInt(KEY_SPEC_VERSION, SPEC_VERSION) }
    }

    /**
     * 周期刷新只做网络取数；离线时不应被 WorkManager 唤醒后再重试两次。
     * 电量低时也不该为了刷新车况反复唤醒——用户主动下拉/点小组件仍会立即刷新。
     */
    fun periodicConstraints(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

    /** 手动刷新：只在离线时等，电量低也必须执行（用户当场点了刷新）。 */
    fun manualConstraints(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
