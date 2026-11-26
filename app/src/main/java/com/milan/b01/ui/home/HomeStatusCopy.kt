package com.milan.b01.ui.home

import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import java.util.Locale

/**
 * 首页状态点的短文案。
 *
 * 主卡只回答“能不能走、要不要处理”：空调是否开着、车身是否有未关；
 * 具体温度归空调卡，具体哪扇门归车身开合卡。
 */
internal fun acChipText(status: VehicleStatus): String = when (acOn(status)) {
    true -> "空调已开"
    false -> "空调已关"
    null -> "空调未知"
}

internal fun bodyChipText(status: VehicleStatus): String = when {
    openPanels(status).isNotEmpty() -> "有未关"
    bodyAllClosed(status) -> "车身已关"
    else -> "状态未知"
}

/** 风量是运行参数：空调关闭或未知时返回 null，不拿最后一次档位当现状。 */
internal fun acAirVolume(status: VehicleStatus): Int? {
    if (acOn(status) != true) return null
    return status.signals["acAirVolume"]
        ?.trim()
        ?.toDoubleOrNull()
        ?.takeIf { it in 1.0..7.0 }
        ?.toInt()
}

/** 只有四类开合都明确关闭时，状态卡才可以收起；任一未知仍展开。 */
internal fun bodyAllClosed(status: VehicleStatus): Boolean =
    doorsOpen(status) == false &&
        hoodOpen(status) == false &&
        status.windowOpen == false &&
        StatusMapper.trunkOpen(status.signals) == false

/** 驻车定义：车速明确为 0，且挡位是 P。未知车速/挡位不压缩成“已驻车”。 */
internal fun isParked(status: VehicleStatus): Boolean =
    status.speedKmh == 0.0 && gearText(status.gear) == "P 挡"

/** 总里程带千位分隔；缺失保持占位符。 */
internal fun odometerText(status: VehicleStatus): String =
    status.odometerKm?.let { String.format(Locale.US, "%,d km", it.toInt()) } ?: "--"
