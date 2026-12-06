package com.milan.b01.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.milan.b01.R
import com.milan.b01.app.MainActivity
import com.milan.b01.data.SettingsRepository
import com.milan.b01.data.VehicleAlertStore
import com.milan.b01.data.VehicleStatus
import com.milan.b01.domain.AlertPreferences
import com.milan.b01.domain.VehicleAlert
import com.milan.b01.domain.VehicleAlertKind
import com.milan.b01.domain.VehicleAlertRules
import com.milan.b01.domain.VehicleAlertSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 车况产品通知：充电、锁车后未关、低电量。
 *
 * 只由一次成功的车况刷新调用，不监听任意状态提交；因此不会在冷启动回放旧快照时
 * 把上个月的“开始充电”再发一遍。去重状态按 VIN 持久化，Worker 每次新进程也能接上。
 */
internal class VehicleAlertNotifier(
    context: Context,
    private val settings: SettingsRepository,
) : VehicleAlertSink {
    private val appContext = context.applicationContext
    private val store = VehicleAlertStore(appContext)
    private val mutex = Mutex()

    override suspend fun onStatus(status: VehicleStatus) = withContext(Dispatchers.IO) {
        // 同一进程里首页轮询与 Worker 可能同时刷新；读-评估-写必须串行，否则两边都会发。
        mutex.withLock {
            val prefs = settings.snapshot()
            val evaluation = VehicleAlertRules.evaluate(
                status = status,
                preferences = AlertPreferences(
                    enabled = prefs.alertsEnabled,
                    chargeEnabled = prefs.chargeAlertsEnabled,
                    securityEnabled = prefs.securityAlertsEnabled,
                    lowSocEnabled = prefs.lowSocAlertsEnabled,
                    lowSocThreshold = prefs.lowSocThreshold,
                ),
                memory = store.read(status.vin),
            )
            // 无论权限/总开关如何都推进边沿，避免用户打开通知时被一夜的旧状态刷屏。
            store.write(status.vin, evaluation.memory)
            if (!prefs.alertsEnabled || !canPost()) return@withLock
            evaluation.alerts.forEach { alert ->
                try {
                    post(status.vin, alert)
                } catch (_: Exception) {
                    // 单个渠道被系统关闭/权限被撤，不影响其它提醒。
                }
            }
        }
    }

    /**
     * 退出登录：清掉按 VIN 的去重边沿，并撤掉通知栏里旧账号的提醒。
     *
     * 只清去重状态不撤通知，会让上一个账号的“充电完成/车窗未关”留在锁屏上；
     * 只撤通知不清边沿，下次登录看到同样的充电状态又会补发一条旧提醒。
     */
    override fun clear() {
        store.clear()
        NotificationManagerCompat.from(appContext).cancelAll()
    }

    private fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    // canPost() 已检查 POST_NOTIFICATIONS 与系统通知总开关；权限可能在检查后被撤销，
    // 外层 per-alert try/catch 会吞掉 SecurityException，lint 在这里看不到该保证。
    @SuppressLint("MissingPermission")
    private fun post(vin: String, alert: VehicleAlert) {
        val channel = channelFor(alert.kind)
        ensureChannel(channel)
        val manager = NotificationManagerCompat.from(appContext)
        manager.notify(notificationId(vin, alert.kind), buildNotification(channel, alert))
    }

    private fun buildNotification(channel: AlertChannel, alert: VehicleAlert) =
        NotificationCompat.Builder(appContext, channel.id)
            // 通知小图标必须是单色 alpha 图形；用 launcher 自适应前景会在状态栏显示成一团白块。
            .setSmallIcon(R.drawable.ic_tesla_car)
            .setContentTitle(alert.title)
            .setContentText(alert.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.message))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            // 不能设 onlyAlertOnce：同一 VIN + 同一类事件复用同一个 id，下一次真实事件
            // （例如第二天再次开始充电）会更新这条通知；onlyAlertOnce 会让它静默更新，
            // 用户只看到横幅换字，没有声音/震动，等于漏提醒。
            .setContentIntent(contentIntent(alert.kind))
            .build()

    private fun contentIntent(kind: VehicleAlertKind): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            appContext,
            kind.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel(channel: AlertChannel) {
        val manager = appContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channel.id) != null) return
        manager.createNotificationChannel(
            NotificationChannel(channel.id, channel.name, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = channel.description
                setShowBadge(true)
            },
        )
    }

    private fun notificationId(vin: String, kind: VehicleAlertKind): Int {
        // 同一 VIN + 同一事件复用同一个 id：重复刷新只更新，不会堆一屏。
        val vinPart = vin.hashCode() and 0x0FFF
        return BASE_ID + vinPart * 10 + kind.ordinal
    }

    private fun channelFor(kind: VehicleAlertKind): AlertChannel = when (kind) {
        VehicleAlertKind.CHARGE_STARTED,
        VehicleAlertKind.CHARGE_COMPLETED,
        VehicleAlertKind.CHARGE_FAULT,
        -> CHARGE_CHANNEL

        VehicleAlertKind.SECURITY_OPEN -> SECURITY_CHANNEL
        VehicleAlertKind.LOW_SOC -> LOW_SOC_CHANNEL
    }

    private data class AlertChannel(
        val id: String,
        val name: String,
        val description: String,
    )

    private companion object {
        /**
         * 提醒 id 的起点；`[com.milan.b01.app.ControlRunNotificationIds]` 的窗口上界
         * 必须 <= 这个值，否则控车前台通知会顶掉一条已发出的提醒。
         */
        const val BASE_ID = 5200

        val CHARGE_CHANNEL = AlertChannel(
            id = "milan_alerts_charge",
            name = "充电提醒",
            description = "开始充电、充电完成与充电故障",
        )
        val SECURITY_CHANNEL = AlertChannel(
            id = "milan_alerts_security",
            name = "安全提醒",
            description = "车辆上锁后仍有车门、车窗或后备箱未关",
        )
        val LOW_SOC_CHANNEL = AlertChannel(
            id = "milan_alerts_low_soc",
            name = "低电量提醒",
            description = "电量首次跌破设定阈值",
        )
    }
}
