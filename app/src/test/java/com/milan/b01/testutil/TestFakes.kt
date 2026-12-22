package com.milan.b01.testutil

import com.milan.b01.data.VehicleStatus
import com.milan.b01.domain.BackgroundTasks
import com.milan.b01.domain.SurfaceEvent
import com.milan.b01.domain.SurfaceNotifier
import com.milan.b01.domain.VehicleAlertSink

/** 记录被断言的调用；其余空转，等价各测试原先的局部空实现。 */
class RecordingBackgroundTasks : BackgroundTasks {

    var cancelledControl = false
    var cancelledRefresh = false
    var scheduleApplied = false

    override fun enqueueControl(pendingId: Long, label: String): Unit = Unit
    override fun cancelAllControl() {
        cancelledControl = true
    }
    override fun cancelStatusRefresh() {
        cancelledRefresh = true
    }
    override fun refreshStatusNow(): Unit = Unit
    override fun refreshStatusSoon(delayMs: Long): Unit = Unit
    override fun applyStatusSchedule() {
        scheduleApplied = true
    }
}

class RecordingSurfaceNotifier : SurfaceNotifier {

    var refreshed = false
        private set

    override suspend fun refresh() {
        refreshed = true
    }
    override suspend fun publish(event: SurfaceEvent) {
        refreshed = true
    }
}

class RecordingVehicleAlertSink : VehicleAlertSink {

    var clearedCount = 0
        private set

    override suspend fun onStatus(status: VehicleStatus): Unit = Unit
    override fun clear() {
        clearedCount++
    }
}
