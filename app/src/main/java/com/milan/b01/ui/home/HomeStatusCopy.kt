package com.milan.b01.ui.home

import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.data.formatNumber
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

/**
 * 自上次充电后的行驶里程。
 *
 * 数据来自本地采样重建的 `SinceCharge.distanceKm`，不是车况里的总里程；
 * 当前充电周期的基线还没建立时保持占位符，不能拿 0 冒充“没动过”。
 */
internal fun sinceChargeValue(km: Double?): String =
    km?.takeIf { it.isFinite() && it >= 0.0 }?.let { "${formatNumber(it)} km" } ?: "--"

internal fun sinceChargeText(km: Double?): String = "自充电后 ${sinceChargeValue(km)}"
