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
        // 空调行/充电卡 0.4.21 新增的只读项：不进指纹就会出现"值变了但界面不动"。
        add(status.signals["windshieldDefrost"].orEmpty())
        add(status.signals["recirculationMode"].orEmpty())
        add(status.signals["rapidCooling"].orEmpty())
        add(status.signals["rapidHeating"].orEmpty())
        add(status.signals["dcInputFastCharge"].orEmpty())
        add(status.signals["acInputSlowCharge"].orEmpty())
        add(status.signals["chargeCompleted"].orEmpty())
        add(status.signals["healthyChargeEnabled"].orEmpty())
        // 0.4.22 遮阳帘/电池预热两行：开关位置与状态文案都读这两个原始信号。
        add(status.signals["roofOpening"].orEmpty())
        add(status.signals["batteryThermalRequest"].orEmpty())
        add(status.signals["leftFrontTirePressureState"].orEmpty())
        add(status.signals["rightFrontTirePressureState"].orEmpty())
        add(status.signals["leftRearTirePressureState"].orEmpty())
        add(status.signals["rightRearTirePressureState"].orEmpty())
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
