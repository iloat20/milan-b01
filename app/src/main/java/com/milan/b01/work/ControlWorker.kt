package com.milan.b01.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.VehicleRepository
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import kotlinx.coroutines.flow.first

/**
 * 磁贴等系统入口触发的一次性控车任务。
 *
 * 磁贴回调不能做网络请求，所以把指令丢给 WorkManager；结束后立即刷新车况快照。
 */
class ControlWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val label = inputData.getString(KEY_COMMAND) ?: return Result.failure()
        val command = ControlCommands.byLabel(label) ?: return Result.failure()
        val session = SessionRepository(applicationContext)
        val stored = session.session.first() ?: return Result.failure()
        if (stored.selectedVin.isBlank()) return Result.failure()
        return try {
            val repository = VehicleRepository(session)
            repository.sendControl(stored.selectedVin, stored.selectedCarType, command)
            StatusRefreshWorker.refreshNow(applicationContext)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 1) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val KEY_COMMAND = "command"
        private const val WORK_NAME = "milan_control_once"

        fun enqueue(context: Context, command: ControlCommand) {
            val request = OneTimeWorkRequestBuilder<ControlWorker>()
                .setInputData(workDataOf(KEY_COMMAND to command.label))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
