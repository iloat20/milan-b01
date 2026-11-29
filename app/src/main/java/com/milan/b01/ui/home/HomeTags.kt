package com.milan.b01.ui.home

import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus

/**
 * 充电卡的只读标签。
 *
 * 全部来自官方 `signalMap` 里的独立位，不做推断：
 * `dcInputFastCharge` 分快/慢充、`acInputSlowCharge` 是枪到位、`chargeCompleted` 是充满截断、
 * `healthyChargeEnabled` 是健康充电开关。缺键就少一个标签，不补默认值。
 */
internal fun chargeTags(status: VehicleStatus): List<String> = buildList {
    if (status.isCharging) {
        StatusMapper.parseBool(status.signals["dcInputFastCharge"])?.let {
            add(if (it) "直流快充" else "交流慢充")
        }
    } else if (StatusMapper.parseBool(status.signals["acInputSlowCharge"]) == true) {
        add("已插枪")
    }
    if (StatusMapper.parseBool(status.signals["chargeCompleted"]) == true) add("已充满")
    if (StatusMapper.parseBool(status.signals["healthyChargeEnabled"]) == true) add("健康充电")
}

/**
 * 极速模式的运行状态。车端有独立运行标志（`rapidCooling`/`rapidHeating`），
 * 只认这两个位：`climateMode` 只能说明冷热方向，证明不了"正在极速"。
 */
internal fun rapidClimateLabel(status: VehicleStatus): String? = when {
    StatusMapper.parseBool(status.signals["rapidCooling"]) == true -> "极速降温中"
    StatusMapper.parseBool(status.signals["rapidHeating"]) == true -> "极速升温中"
    else -> null
}

/** 胎压告警位 → 文案。0 正常 / 1 欠压 / 2 过压；其它值不猜。 */
internal fun tyreAlertLabel(state: String?): String? = when (state?.trim()) {
    "1" -> "欠压"
    "2" -> "过压"
    else -> null
}

/** 遮阳帘开度 0..100；未上报或越界时为 null（不把缺失当"已关"）。 */
internal fun sunshadeOpening(status: VehicleStatus): Double? =
    status.signals["roofOpening"]?.trim()?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it in 0.0..100.0 }

/** 电池预热运行位：`1186=4` 是预热中；缺失/其它值返回 null（不猜"关着"）。 */
internal fun batteryPreheatActive(status: VehicleStatus): Boolean? = when (
    status.signals["batteryThermalRequest"]?.trim()?.toIntOrNull()
) {
    4 -> true
    null -> null
    else -> false
}
