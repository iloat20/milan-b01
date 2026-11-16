package com.milan.b01.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.VehicleRepository
import androidx.glance.appwidget.updateAll
import com.milan.b01.tile.AcTileService
import com.milan.b01.tile.LockTileService
import com.milan.b01.tile.StatusTileService
import com.milan.b01.widget.StatusWidget
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * 后台车况刷新：把最新车况写进 StatusCache 并刷新桌面小组件。
 *
 * 说明：控车与车况查询都需要登录态，这里复用 DataStore 中的会话；
 * 若会话过期或网络失败，只记录错误文案，不做交互式登录。
 */
class StatusRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val session = SessionRepository(applicationContext)
        val stored = session.session.first() ?: return Result.success()
        val cache = StatusCache(applicationContext)
        return try {
            val repository = VehicleRepository(session)
            val vehicles = repository.listVehicles()
            val target = vehicles.firstOrNull { it.vin == stored.selectedVin } ?: vehicles.firstOrNull()
            if (target == null) {
                cache.writeError("账号下没有可用的车辆")
                StatusWidget().updateAll(applicationContext)
                StatusTileService.refresh(applicationContext)
                AcTileService.refresh(applicationContext)
                LockTileService.refresh(applicationContext)
                return Result.success()
            }
            val status = repository.loadStatus(target.vin, target.carType)
            cache.write(status, target.nickname.ifBlank { "我的 B01" })
            runCatching { HistoryRepository(applicationContext).record(status) }
            StatusWidget().updateAll(applicationContext)
            StatusTileService.refresh(applicationContext)
                AcTileService.refresh(applicationContext)
                LockTileService.refresh(applicationContext)
            Result.success()
        } catch (e: Exception) {
            cache.writeError(e.message ?: "后台刷新失败")
            StatusWidget().updateAll(applicationContext)
            StatusTileService.refresh(applicationContext)
                AcTileService.refresh(applicationContext)
                LockTileService.refresh(applicationContext)
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val PERIODIC_NAME = "milan_status_periodic"
        private const val ONCE_NAME = "milan_status_once"
        const val INTERVAL_MINUTES = 15L

        /** 15 分钟一次的后台刷新（WorkManager 最小周期）。 */
        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<StatusRefreshWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** 立即刷新一次（小组件按钮、应用内下拉刷新后调用）。 */
        fun refreshNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONCE_NAME,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<StatusRefreshWorker>().build(),
            )
        }
    }
}
