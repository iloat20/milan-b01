package com.milan.b01.domain

/**
 * 系统后台调度端口。
 *
 * `domain` 只表达“排一条控车 / 停后台 / 立即同步”的意图；WorkManager 的
 * 具体类名、tag、约束留在 `work` 层。这样 UseCase 与 WorkManager 解耦，
 * 退出登录、清缓存、设置页也不需要各自 import Worker。
 */
interface BackgroundTasks {
    fun enqueueControl(pendingId: Long, label: String)

    fun cancelAllControl()

    fun cancelStatusRefresh()

    fun refreshStatusNow()

    fun applyStatusSchedule()
}
