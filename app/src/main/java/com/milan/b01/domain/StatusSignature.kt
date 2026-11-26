package com.milan.b01.domain

import com.milan.b01.data.VehicleStatus

/**
 * 小组件推送节流用的状态指纹。
 *
 * 只包含**界面真实消费**的字段：漏字段会让新增展示项在 60 秒窗口内不更新；
 * 把整个 `signals` 丢进来则会让任意原始信号抖动都触发 RemoteViews 重建，白耗电。
 * VIN 必须在内：换到另一台同名车但数值恰好相同时，不能继续显示上一台车的镜像。
 */
internal object StatusSignature {

    fun of(status: VehicleStatus, name: String): String = buildList {
        add(status.vin)
        add(name)
        add(status.soc?.toString().orEmpty())
        add(status.rangeKm?.toString().orEmpty())
        add(status.chargeState?.toString().orEmpty())
        add(status.locked?.toString().orEmpty())
        add(status.signals["acSwitch"].orEmpty())
        add(status.isCharging.toString())
        add(status.windowOpen?.toString().orEmpty())
        add(status.sentryOn?.toString().orEmpty())
        add(status.signals["doorOpen"].orEmpty())
        add(status.signals["bbcmBackDoorStatus"].orEmpty())
        add(status.odometerKm?.toString().orEmpty())
        add(status.speedKmh?.toString().orEmpty())
        add(status.insideTempC?.toString().orEmpty())
        add(status.chargeRemainMinutes?.toString().orEmpty())
        add(status.gear.orEmpty())
        add(status.tyrePressures.joinToString(",") { it?.toString().orEmpty() })
        add(status.latitude?.toString().orEmpty())
        add(status.longitude?.toString().orEmpty())
    }.joinToString("|")
}
