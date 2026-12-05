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
import com.milan.b01.domain.SurfaceEvent
import com.milan.b01.protocol.ControlCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pendingId = intent?.getLongExtra(EXTRA_PENDING_ID, 0L) ?: 0L
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty()
        // 先挂前台通知：超过 5 秒不 startForeground 会被系统直接按 ANR 杀掉。
        // 挂不上（FGS 限制/权限被撤）时**必须立刻停下**：继续跑完再 stopSelf 的话，
        // 系统会在 5 秒后抛 "did not call startForeground" 把进程打死。
        // 队列行仍在 PENDING，WorkManager 那条 Work 会接住这次下发。
        val foreground = runCatching { startForeground(notificationId(), notification(label)) }
        if (foreground.isFailure) {
            Log.w(TAG, "startForeground failed, leave it to WorkManager", foreground.exceptionOrNull())
            stopSelf(startId)
            return START_NOT_STICKY
        }

        scope.launch {
            try {
                val command = ControlCommands.byLabel(label)
                val app = AppUseCases.of(this@ControlRunService)
                if (command != null && pendingId > 0L) {
                    app.executeControl.runQueued(pendingId, command)
                    // 控车后立刻换一份车况：续航、SOC、以及桌面右上角"车况 HH:mm"不能停在上一条。
                    // 超时只放弃这一遍，不把已经生效的指令改成失败。
                    withTimeoutOrNull(STATUS_REFRESH_TIMEOUT_MS) { app.statusRefresh.execute() }
                    // 车端遥测普遍晚几秒才反映刚下发的指令；只拉一次拿到的是"指令前"的快照，
                    // 桌面看起来像没生效（"解锁了还显示已上锁"）。这条前台服务是小组件/磁贴的
                    // 入口，App 往往已经退到后台，没有首页 30 秒轮询兜底；交给后台补两遍：
                    // 2 秒先抢第一帧，6 秒后再兜一次慢遥测，既不把前台通知拖到十几秒，
                    // 进程被回收后这两次补拉也还在队列里。
                    app.backgroundTasks.refreshStatusSoon(FIRST_STATUS_LAG_MS)
                    app.backgroundTasks.refreshStatusSoon(SECOND_STATUS_LAG_MS)
                    // 最后再画一次：让桌面停在"收口 + 已换新车况"的这一帧，而不是点击时
                    // 画的"执行中"或启动器在点击动画结束后贴回来的旧 RemoteViews。
                    // 走同一条事件总线，和收口事件合并成一帧，避免两次 Glance 重建打架。
                    withTimeoutOrNull(FINAL_REPAINT_TIMEOUT_MS) {
                        app.surfaceNotifier.publish(SurfaceEvent.Reset("run-service-final"))
                    }
                }
            } catch (_: Exception) {
                // 展示链路兜底：队列里的行仍是 PENDING/RUNNING，Worker 与下一次重放都会接着处理。
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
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

    private fun notificationId(): Int = BASE_NOTIFICATION_ID + counter.incrementAndGet()

    companion object {
        private const val TAG = "Milan"
        private const val CHANNEL_ID = "milan_control_run"
        private const val BASE_NOTIFICATION_ID = 4100
        private const val EXTRA_PENDING_ID = "pending_id"
        private const val EXTRA_LABEL = "label"
        private const val STATUS_REFRESH_TIMEOUT_MS = 6_000L
        /** 收口后最后一次桌面重画的上限；只为不漏帧，失败也不影响控车结论。 */
        private const val FINAL_REPAINT_TIMEOUT_MS = 1_500L
        /** 第一段补拉：车端刚写完指令、遥测开始翻面的最早窗口。 */
        private const val FIRST_STATUS_LAG_MS = 2_000L
        /** 第二段补拉：接在第一段之后 6 秒，覆盖仍滞后的慢遥测（总计约 8 秒）。 */
        private const val SECOND_STATUS_LAG_MS = 6_000L

        private val counter = AtomicInteger()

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
                .onFailure { Log.w(TAG, "control run service not started", it) }
        }
    }
}
