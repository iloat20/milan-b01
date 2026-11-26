package com.milan.b01.ui.home

import com.milan.b01.data.VehicleStatus
import java.util.Locale
import kotlin.math.abs

/**
 * 充电/电池数据的唯一出口。
 *
 * 这些指标只属于充电详情卡，不再在胎压卡里重复一遍；未充电时功率不输出 0.0 kW。
 */
internal fun packVoltage(status: VehicleStatus): Double? =
    signalNumber(status, "batteryVoltage", "batteryVoltageV", "packVoltage")
        ?.takeIf { it > 50.0 }

internal fun packCurrent(status: VehicleStatus): Double? =
    signalNumber(status, "batteryCurrent", "batteryCurrentA", "packCurrent")

internal fun batteryTempC(status: VehicleStatus): Double? =
    signalNumber(status, "minBatteryTemp", "minBatteryTemperatureC")
        ?.takeIf { it in -40.0..100.0 }

/** 只有明确在充电时才报功率；否则 0.0 kW 会被误读成“正在充电但没功率”。 */
internal fun chargePowerKw(status: VehicleStatus): Double? {
    if (!status.isCharging) return null
    val voltage = packVoltage(status) ?: return null
    val current = packCurrent(status) ?: return null
    return abs(voltage * current) / 1000.0
}

internal fun batteryVoltageText(status: VehicleStatus): String =
    packVoltage(status)?.let { String.format(Locale.US, "%.0f V", it) } ?: "--"

internal fun batteryTempText(status: VehicleStatus): String =
    batteryTempC(status)?.let { String.format(Locale.US, "%.0f °C", it) } ?: "--"

internal fun chargePowerText(status: VehicleStatus): String =
    chargePowerKw(status)?.let { String.format(Locale.US, "%.1f kW", it) } ?: "--"

private fun signalNumber(status: VehicleStatus, vararg keys: String): Double? =
    keys.asIterable().firstNotNullOfOrNull { key ->
        status.signals[key]?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
