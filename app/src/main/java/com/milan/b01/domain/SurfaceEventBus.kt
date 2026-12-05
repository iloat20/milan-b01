package com.milan.b01.domain

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 进程级类型化事件总线。
 *
 * 只承载“桌面需要重画”的通知，不承载业务状态：控车相位仍以队列行/镜像为准。
 * `DROP_OLDEST` 是刻意的：桌面只需要最新一帧，积压 64 条历史事件没有意义；
 * 事件被丢弃时下一次重画仍会读到最新镜像。
 */
class SurfaceEventBus {

    private val buffer = MutableSharedFlow<SurfaceEvent>(
        // replay=1：协调器是 lazy 启动的，第一条事件可能比 collector 先到；
        // 留一条最新事件给刚订阅的 collector，避免第一次点击的“执行中”帧丢掉。
        replay = 1,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val events: SharedFlow<SurfaceEvent> = buffer.asSharedFlow()

    suspend fun publish(event: SurfaceEvent) {
        buffer.emit(event)
    }

    /** 非挂起入口，给不能 suspend 的旧回调兜底。 */
    fun tryPublish(event: SurfaceEvent): Boolean = buffer.tryEmit(event)
}
