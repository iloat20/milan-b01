package com.milan.b01.domain

import com.milan.b01.data.VehicleStatus

/**
 * 能力门禁：入口只在**车自己上报过对应信号**时才出现。
 *
 * 遮阳帘（`1724 roofOpening`）与电池预热（`1186 batteryThermalRequest`）都是车型相关功能：
 * B01 上到底有没有硬件、云端接不接受这条 cmdid，客户端无从得知。与其给一个点了会失败、
 * 或者对没有硬件的车也显示按钮的入口，不如让车况自己说话——信号在，按钮才在。
 */
object ControlCapability {

    /** 遮阳帘：`roofOpening` 上报即可判断开度，也就说明车上有这套机构。 */
    fun sunshade(status: VehicleStatus): Boolean =
        status.signals["roofOpening"]?.trim()?.toDoubleOrNull()?.isFinite() == true

    /** 电池预热：`batteryThermalRequest` 上报才说明车端有热管理请求位。 */
    fun batteryPreheat(status: VehicleStatus): Boolean =
        status.signals["batteryThermalRequest"]?.trim()?.toIntOrNull() != null
}
