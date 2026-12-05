package com.milan.b01.work

import android.content.Context
import androidx.work.WorkManager
import com.milan.b01.domain.BackgroundTasks
import com.milan.b01.util.ignoreFailure

/**
 * [BackgroundTasks] 的 WorkManager 实现。
 *
 * 所有 Worker 的调度细节都留在 `work` 包内：domain 不需要知道
 * `ControlWork.TAG`、周期任务名或 WorkManager 单例的存在。
 */
class WorkManagerBackgroundTasks(context: Context) : BackgroundTasks {

    private val appContext = context.applicationContext

    override fun enqueueControl(pendingId: Long, label: String) {
        ControlWork.enqueue(appContext, pendingId, label)
    }

    override fun cancelAllControl() {
        // 先撤控车 Work，再清队列：只清表不撤 Work 的话，已经排队的 Worker
        // 仍可能启动，拿旧账号的密码去发一条已从表里删掉的指令。
        ignoreFailure {
            WorkManager.getInstance(appContext).cancelAllWorkByTag(ControlWork.TAG)
        }
    }

    override fun cancelStatusRefresh() {
        StatusRefreshWorker.cancelAll(appContext)
    }

    override fun refreshStatusNow() {
        StatusRefreshWorker.refreshNow(appContext)
    }

    override fun refreshStatusSoon(delayMs: Long) {
        StatusRefreshWorker.refreshSoon(appContext, delayMs)
    }

    override fun applyStatusSchedule() {
        StatusRefreshWorker.applySchedule(appContext)
    }
}
