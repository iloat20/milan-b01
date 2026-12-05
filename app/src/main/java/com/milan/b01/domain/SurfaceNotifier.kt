package com.milan.b01.domain

/**
 * 桌面展示端口。
 *
 * `domain` 只声明“该刷新桌面了”，具体刷小组件还是磁贴由外层实现。
 * 这样 UseCase 不再直接 import `widget.SurfaceRefresher`，单测也不必把 Glance
 * 拖进 Robolectric。
 *
 * [publish] 是新的默认入口：生产实现把事件送进 [SurfaceEventBus]，由协调器防抖后
 * 统一重画；测试里的旧 `SurfaceNotifier { ... }` 只需实现 [refresh]，
 * [publish] 默认回退到它，断言“刷过一次”仍然成立。
 */
interface SurfaceNotifier {

    suspend fun refresh()

    suspend fun publish(event: SurfaceEvent) {
        refresh()
    }
}
