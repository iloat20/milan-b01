package com.milan.b01.data

import org.json.JSONObject

/**
 * 能耗主体的取数结果。
 *
 * - [raw]：最终采用的那份响应（近 7 天优先，空壳时用历史窗口）；
 * - [error]：两次请求里最后一个异常，供上层在整页无数据时抛出。
 */
internal data class EnergyMileage(
    val raw: JSONObject?,
    val error: Throwable?,
)

/**
 * 近 7 天 → 提车至今的两级取数。
 *
 * 补拉条件按报表内容判断：服务端存在“200 但只有一个空壳”的情况，不能只看请求是否成功。
 * 不再为逐段行程多打一次历史窗口——国内账号的 `drivingRecordList` 恒为空
 * （见 docs/review/2026-11-21-接入云端逐段行程.md 的取证），多打一次只多一次等待。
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
    val detailResult = if (recentReport == null || recentReport.isEmpty) detail() else null
    val raw = if (recentReport != null && !recentReport.isEmpty) {
        recentResult.getOrNull()
    } else {
        detailResult?.getOrNull() ?: recentResult.getOrNull()
    }
    return EnergyMileage(raw, detailResult?.exceptionOrNull() ?: recentResult.exceptionOrNull())
}
