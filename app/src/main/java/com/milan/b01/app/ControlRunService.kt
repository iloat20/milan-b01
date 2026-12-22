package com.milan.b01.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.milan.b01.R
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.util.ignoreFailure
import com.milan.b01.widget.SurfaceRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 桌面小组件 / 快捷磁贴点下去之后的"立刻执行"。
 *
 * 这两个入口只能落库 + 入队，真正发送平时交给 WorkManager。问题是在待机、省电或配额受限时，
 * 一次性的加速 Work 仍可能被压几分钟，桌面就一直停在"已排队"——用户以为没点上。
 *
 * 这里用前台服务把"已经落库的 PENDING 行"在本进程内跑掉：只 claim 不新建，
 * 所以不会和 Worker 下发两遍；进程被系统回收的风险也从"几分钟的待机窗口"缩到"这 3 秒"。
 *
 * 第 12 版起 Android 允许"用户操作小组件"这类可见交互启动前台服务；启动失败时静默退出，
 * WorkManager 那条 Work 还在，链路不受影响。
 */
class ControlRunService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    /** 服务被销毁时取消本作用域，避免补拉协程在服务结束后继续在 IO 上挂着。 */
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pendingId = intent?.getLongExtra(EXTRA_PENDING_ID, 0L) ?: 0L
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty()
        // 先挂前台通知：超过 5 秒不 startForeground 会被系统直接按 ANR 杀掉。
        // 挂不上（FGS 限制/权限被撤）时**必须立刻停下**：继续跑完再 stopSelf 的话，
        // 系统会在 5 秒后抛 "did not call startForeground" 把进程打死。
        // 队列行仍在 PENDING，WorkManager 那条 Work 会接住这次下发。
        val notificationId = notificationId()
        val foreground = runCatching { startForeground(notificationId, notification(label)) }
        if (foreground.isFailure) {
            Log.w(TAG, "startForeground failed, leave backpull to WorkManager", foreground.exceptionOrNull())
            // FGS 起不来：本进程内补拉无法进行，才把两遍车况补拉退给 WorkManager
            // （StatusRefreshWorker 的两条延迟链）。下发仍由 enqueueControl 排下的 Worker 接住。
            ignoreFailure {
                val app = AppUseCases.of(this)
                app.backgroundTasks.refreshStatusSoon(FIRST_STATUS_LAG_MS)
                app.backgroundTasks.refreshStatusSoon(SECOND_STATUS_LAG_MS)
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }

        scope.launch {
            val app = AppUseCases.of(this@ControlRunService)
            try {
                val command = ControlCommands.byLabel(label)
                if (command != null && pendingId > 0L) {
                    app.executeControl.runQueued(pendingId, command)
                    // 控车后立刻换一份车况：续航、SOC、以及桌面右上角"车况 HH:mm"不能停在上一条。
                    // 这一遍的预算是 [STATUS_REFRESH_TIMEOUT_MS]；超时只放弃这一遍，
                    // 不把已经生效的指令改成失败。收口前的回执/遥测轮询若刚拉过同一台车的
                    // 新鲜车况（3s 内），跳过这一遍全量回拉，+2s/+6s 兜底节奏不变。
                    val activeVin = app.session.snapshot()?.selectedVin.orEmpty()
                    val immediateFresh = activeVin.isNotBlank() &&
                        app.vehicles.hasFreshStatus(activeVin)
                    if (!immediateFresh) {
                        withTimeoutOrNull(STATUS_REFRESH_TIMEOUT_MS) { app.statusRefresh.execute() }
                    }
                    // 收口已完成：通知从"正在执行「label」"切到中性的"正在同步车辆状态"，
                    // 不让执行中文案跟着后面两遍补拉挂到十几秒。
                    notifySyncing(notificationId)
                    // 车端遥测普遍晚几秒才反映刚下发的指令；只拉一次拿到的是"指令前"的快照，
                    // 桌面看起来像没生效。补拉留在本前台服务内做，不再各起一条 Work：
                    // 时序＝立即刷新(≤6s 预算) → +2s 第一帧 → 再 +6s 慢遥测。
                    backpullInService(app)
                }
            } catch (e: CancellationException) {
                // 取消不是执行结果：必须继续向上抛，不能被兜底吞成普通失败。
                throw e
            } catch (_: Exception) {
                // 展示链路兜底：队列里的行仍是 PENDING/RUNNING，Worker 与下一次重放都会接着处理。
            } finally {
                // 收口帧必须在服务还活着时画完。协调器的重画是进程内异步的：commit → 总线 →
                // 150ms 防抖 → Glance IPC；这里一 stopSelf，进程随时被回收，那一帧就丢了，
                // 桌面停在"执行中/已下发"，直到打开 App 触发回前台重画才变。
                ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }
                // 存活上限：指令收口（受控车总线超时约束）+ 6s 首遍刷新预算 + 8s 两遍补拉；
                // 补拉结束、收口帧画完即 stopSelf，不挂空通知。
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    /** FGS 存活期内的两遍补拉；服务被取消/停止时直接退出，不再补。 */
    private suspend fun backpullInService(app: AppUseCases) {
        for (lag in listOf(FIRST_STATUS_LAG_MS, SECOND_STATUS_LAG_MS)) {
            try {
                delay(lag)
            } catch (_: CancellationException) {
                return
            }
            ignoreFailure { app.statusRefresh.execute() }
        }
    }

    /** 收口后把通知文案切成中性的"同步车况"，不再占用"正在执行控车指令"。 */
    private fun notifySyncing(id: Int) {
        ignoreFailure {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(
                id,
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_tesla_car)
                    .setContentTitle("正在同步车辆状态")
                    .setPriority(NotificationCompat.PRIORITY_MIN)
                    .setOnlyAlertOnce(true)
                    .setSilent(true)
                    .setOngoing(true)
                    .build(),
            )
        }
    }

    private fun notification(label: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "控车执行", NotificationManager.IMPORTANCE_MIN).apply {
                    setShowBadge(false)
                    enableVibration(false)
                },
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tesla_car)
            .setContentTitle(if (label.isBlank()) "正在执行控车指令" else "正在执行「$label」")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .build()
    }

    private fun notificationId(): Int = ControlRunNotificationIds.next()

    companion object {
        private const val TAG = "Milan"
        private const val CHANNEL_ID = "milan_control_run"
        private const val EXTRA_PENDING_ID = "pending_id"
        private const val EXTRA_LABEL = "label"
        private const val STATUS_REFRESH_TIMEOUT_MS = 6_000L

        /** 第一段补拉：车端刚写完指令、遥测开始翻面的最早窗口。 */
        private const val FIRST_STATUS_LAG_MS = 2_000L

        /** 第二段补拉：接在第一段之后 6 秒，覆盖仍滞后的慢遥测（总计约 8 秒）。 */
        private const val SECOND_STATUS_LAG_MS = 6_000L

        /**
         * 入队成功后立刻拉起执行；[label] 只用于通知文案，真正的指令以队列行为准。
         *
         * 不抛异常：起不来（后台限制、系统拒绝）就让 WorkManager 那条 Work 继续负责。
         */
        fun start(context: Context, pendingId: Long, label: String) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ControlRunService::class.java)
                .putExtra(EXTRA_PENDING_ID, pendingId)
                .putExtra(EXTRA_LABEL, label)
            runCatching { ContextCompat.startForegroundService(appContext, intent) }
                .onFailure { error ->
                    Log.w(TAG, "control run service not started", error)
                    // P2：startForegroundService 抛错时 onStartCommand 根本不会执行，原先放在
                    // onStartCommand 失败分支里的 WM 兜底补拉永远触发不到。在这里补上：
                    // 服务成功拉起后由 onStartCommand 内部 startForeground 的失败分支负责，
                    // 两条路径互斥，不会重复排。
                    ignoreFailure {
                        val app = AppUseCases.of(appContext)
                        app.backgroundTasks.refreshStatusSoon(FIRST_STATUS_LAG_MS)
                        app.backgroundTasks.refreshStatusSoon(SECOND_STATUS_LAG_MS)
                    }
                }
        }
    }
}
