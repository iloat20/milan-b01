package com.milan.b01.domain

import com.milan.b01.data.VehicleStatus

/** 车况刷新后的产品通知端口；domain 不依赖 Android 通知实现。 */
fun interface VehicleAlertSink {
    suspend fun onStatus(status: VehicleStatus)

    /**
     * 退出登录/清空账号时丢弃去重边沿与已发通知。
     *
     * 默认空实现：测试替身与“只关心 onStatus”的调用方不必实现；真正的通知实现会
     * 同时清掉本机通知栏里仍挂着的旧账号提醒。
     */
    fun clear() = Unit
}
