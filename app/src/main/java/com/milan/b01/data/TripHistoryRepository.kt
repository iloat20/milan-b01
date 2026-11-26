package com.milan.b01.data

import android.content.Context

/**
 * 本机行程历史的清库入口。
 *
 * 数据页不再重建或展示逐段行程；`Trip` 模型与 `trip_samples` 表仍保留为历史兼容层，
 * 只在清缓存/退出登录时清空。采样重建与地址回填接口没有生产调用，已移除，
 * 避免继续把无人读取的行程列表挂在启动或刷新路径上。
 */
class TripHistoryRepository(context: Context) {

    private val store = TripSampleStore(context)

    suspend fun clear() = store.clear()
}
