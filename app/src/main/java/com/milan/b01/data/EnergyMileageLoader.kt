package com.milan.b01.data

import org.json.JSONObject

/**
 * 能耗主体的取数结果。
 *
 * - [raw]：最终采用的那份响应（近 7 天优先，空壳时用历史窗口）；
 * - [trips]：只用于"近 7 天没给逐段行程"时覆盖，趋势与今日数字不受影响；
 * - [error]：两次请求里最后一个异常，供上层在整页无数据时抛出。
 */
internal data class EnergyMileage(
    val raw: JSONObject?,
    val trips: List<ServerTrip>?,
    val error: Throwable?,
)

/**
 * 近 7 天 → 提车至今的两级取数。
 *
 * 为什么补拉条件不是"报表为空"：近 7 天的 `mileage/energy/detail` 经常只返回
 * `detail[]` 的逐日里程（`day` + `accumulatedMileage`），逐段行程在更宽的历史窗口里。
 * 只看 `isEmpty` 会让数据页有里程卡、却没有行程卡。
 */
internal suspend fun loadEnergyMileage(
    recent: suspend () -> Result<JSONObject>,
    detail: suspend () -> Result<JSONObject>,
    nowMs: Long,
    vin: String,
): EnergyMileage {
    val recentResult = recent()
    val recentReport = recentResult.getOrNull()
        ?.let { EnergyParser.parse(it, weekly = null, composition = null, nowMs = nowMs, vin = vin) }
    val needDetail = recentReport == null || recentReport.isEmpty || recentReport.serverTrips.isEmpty()
    val detailResult = if (needDetail) detail() else null
    val detailReport = detailResult?.getOrNull()
        ?.let { EnergyParser.parse(it, weekly = null, composition = null, nowMs = nowMs, vin = vin) }
    val raw = if (recentReport != null && !recentReport.isEmpty) {
        recentResult.getOrNull()
    } else {
        detailResult?.getOrNull() ?: recentResult.getOrNull()
    }
    val trips = detailReport?.serverTrips
        ?.takeIf { it.isNotEmpty() && recentReport?.serverTrips.isNullOrEmpty() }
    return EnergyMileage(raw, trips, detailResult?.exceptionOrNull() ?: recentResult.exceptionOrNull())
}
