package com.milan.b01.domain

/**
 * 桌面展示端口。
 *
 * `domain` 只声明“该刷新桌面了”，具体刷小组件还是磁贴由外层实现。
 * 这样 UseCase 不再直接 import `widget.SurfaceRefresher`，单测也不必把 Glance
 * 拖进 Robolectric。
 */
fun interface SurfaceNotifier {
    suspend fun refresh()
}
