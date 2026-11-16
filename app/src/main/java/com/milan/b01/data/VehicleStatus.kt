package com.milan.b01.data

import kotlin.math.abs

/** 一台车。 */
data class Vehicle(
    val vin: String,
    val carType: String,
    val nickname: String,
)

/** 一次车况快照。字段缺失保持 null，界面按缺失渲染。 */
data class VehicleStatus(
    val vin: String,
    val capturedAtMs: Long,
    val soc: Double?,
    val rangeKm: Double?,
    val odometerKm: Double?,
    val insideTempC: Double?,
    val gear: String?,
    val locked: Boolean?,
    val chargeState: Int?,
    val chargeRemainMinutes: Double?,
    val speedKmh: Double?,
    val tyrePressures: List<Double?>,
    val latitude: Double?,
    val longitude: Double?,
    val signals: Map<String, String>,
) {
    val isCharging: Boolean get() = chargeState != null && chargeState != 0
}

/** 把命名信号映射成车况快照。 */
object StatusMapper {

    fun map(vin: String, capturedAtMs: Long, signals: Map<String, String>): VehicleStatus {
        return VehicleStatus(
            vin = vin,
            capturedAtMs = capturedAtMs,
            soc = number(signals, "soc") ?: number(signals, "preciseSoc"),
            rangeKm = number(signals, "expectedMileage")
                ?: number(signals, "liveRemainingRange")
                ?: number(signals, "electricRangeStandard"),
            odometerKm = number(signals, "totalMileage"),
            insideTempC = number(signals, "interiorTemp"),
            gear = signals["gearStatus"],
            locked = bool01(signals["driverDoorLockStatus"]),
            chargeState = int(signals, "chargeState"),
            chargeRemainMinutes = number(signals, "chargeRemainTime"),
            speedKmh = number(signals, "speed"),
            tyrePressures = listOf(
                number(signals, "leftFrontTirePressure"),
                number(signals, "rightFrontTirePressure"),
                number(signals, "leftRearTirePressure"),
                number(signals, "rightRearTirePressure"),
            ),
            latitude = number(signals, "latitude"),
            longitude = number(signals, "longitude"),
            signals = signals,
        )
    }

    private fun value(signals: Map<String, String>, key: String): String? =
        signals[key]?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    private fun number(signals: Map<String, String>, key: String): Double? =
        value(signals, key)?.toDoubleOrNull()

    private fun int(signals: Map<String, String>, key: String): Int? = number(signals, key)?.toInt()

    private fun bool01(raw: String?): Boolean? = when (raw?.trim()) {
        "0" -> false
        "1" -> true
        else -> null
    }

    /** 胎压原始值可能是 bar 或 kPa，>10 视为 kPa。 */
    fun normalisePressure(raw: Double?): Double? = raw?.let { if (abs(it) > 10) it / 100.0 else it }
}
