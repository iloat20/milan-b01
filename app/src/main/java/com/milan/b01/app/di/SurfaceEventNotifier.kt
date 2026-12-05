package com.milan.b01.app.di

import com.milan.b01.domain.SurfaceEvent
import com.milan.b01.domain.SurfaceEventBus
import com.milan.b01.domain.SurfaceNotifier

/**
 * 生产桌面端口：把 [SurfaceNotifier] 的调用翻译成 [SurfaceEventBus] 事件。
 *
 * 保留 [refresh] 是为了兼容旧调用点（登出、清缓存等）；它也会进入同一条总线，
 * 由协调器合并，不再直接碰 Glance。
 */
class SurfaceEventNotifier(private val bus: SurfaceEventBus) : SurfaceNotifier {

    override suspend fun refresh() {
        bus.publish(SurfaceEvent.Refresh("legacy-refresh"))
    }

    override suspend fun publish(event: SurfaceEvent) {
        bus.publish(event)
    }
}
