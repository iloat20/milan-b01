package com.milan.b01.data

import org.json.JSONArray
import org.json.JSONObject

/** 趋势图上的一个点：`label` 是日期/周次，`value` 是 kWh、km 或 kWh/100km。 */
data class EnergyPoint(val label: String, val value: Double, val endLabel: String? = null)

/**
 * 能耗看板数据。每个字段只有一个来源，且都是 leapauto 已验证过的接口契约：
 *
 * - 综合能耗 ← `getLastNweeks100kmECAndRank`
 * - 近 7 天里程 / 累计能耗 / 总里程 / 提车天数 ← `mileage/energy/detail`
 *
 * 为什么不再"别名 + 猜"：旧实现把任意含 `day`/`value` 的数组都当成能耗趋势，
 * 服务端多返回一个行程列表（点数更多）就能把 6 周趋势整段顶掉；字段名换个大小写，
 * 累计能耗与总里程也会直接读空。这两类错都不会报错，只会让页面显示另一组数字。
 */
data class EnergyReport(
    /** 综合能耗（kWh/100km），来自周能耗接口的 `rankResult.hundredKmEC`。 */
    val averageConsumption: Double? = null,
    /** 累计能耗（kWh），来自里程明细的 `data.totalEnergy`。 */
    val cumulativeEnergyKwh: Double? = null,
    /** 总里程（km），来自里程明细的 `data.totalmileage`。 */
    val totalMileageKm: Double? = null,
    /** 提车天数，来自里程明细的 `data.deliveryDays`。 */
    val deliveryDays: Int? = null,
    /** 近 7 天行驶里程（km），由最近 7 行 `accumulatedMileage` 求和。 */
    val recentMileageKm: Double? = null,
    /** 近 7 天每日里程，`label` 为服务端返回的 `day`（ISO 日期）。 */
    val mileageTrend: List<EnergyPoint> = emptyList(),
    val capturedAtMs: Long = 0L,
) {
    val isEmpty: Boolean
        get() = averageConsumption == null &&
            cumulativeEnergyKwh == null &&
            totalMileageKm == null &&
            deliveryDays == null &&
            recentMileageKm == null &&
            mileageTrend.isEmpty()

    /** 是否有任何可展示的车端数据。 */
    val hasAnyData: Boolean
        get() = !isEmpty

    /**
     * 综合能耗：服务端给了就直接用；只给了累计能耗与总里程时按 "累计 ÷ 里程" 推算。
     * 结果限制在 1–60 kWh/100km，避免脏字段算出离谱数字。
     */
    val derivedAverageConsumption: Double?
        get() {
            // 0.0 是脏字段/空值占位，不是“零电耗”；不能让它挡住累计÷里程的推算。
            averageConsumption?.takeIf { it > 0.0 }?.let { return it }
            val energy = cumulativeEnergyKwh ?: return null
            val mileage = totalMileageKm?.takeIf { it > 1.0 } ?: return null
            val value = energy / mileage * 100.0
            return value.takeIf { it.isFinite() && it in 1.0..60.0 }
        }
}

/**
 * 两个能耗接口的解析器。
 *
 * 只认已验证的字段名与结构；字段缺失就是 null，绝不用"同名近似字段"顶上。
 * 这样界面上每个数字都能追到一个确定的接口字段。
 */
object EnergyParser {

    /** 近 7 天里程接口固定展示最近 7 个**日期**。 */
    private const val RECENT_MILEAGE_ROWS = 7

    /** 数值上限：超过这个量级一定是脏数据（时间戳、ID 之类混进了数值字段）。 */
    private const val MAX_VALUE = 1e12

    /** 每个数值字段都新建 Regex 会反复编译同一个模式；数据页一次刷新要解析几十个值。 */
    private val NUMBER = Regex("-?\\d+(?:\\.\\d+)?")

    /** JSON 里常见的“非空字符串”字段：null、JSONObject.NULL、空白都算缺失。 */
    private fun JSONObject.text(key: String): String? = opt(key)?.takeIf { it != JSONObject.NULL }?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * 合并两份响应。任何一份为 null 表示该请求失败，其余字段照常可用。
     *
     * @param nowMs 时间基准；只用于 `capturedAtMs`，解析本身不读系统时间。
     */
    fun parse(
        recentMileage: JSONObject? = null,
        weekly: JSONObject? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): EnergyReport {
        val mileage = recentMileage?.let(::parseMileage)
        val week = weekly?.let(::parseWeekly)

        return EnergyReport(
            averageConsumption = week?.overallConsumption,
            cumulativeEnergyKwh = mileage?.cumulativeEnergyKwh,
            totalMileageKm = mileage?.totalMileageKm,
            deliveryDays = mileage?.deliveryDays,
            recentMileageKm = mileage?.recentMileageKm,
            mileageTrend = mileage?.daily.orEmpty(),
            capturedAtMs = nowMs,
        )
    }

    // ------------------------------------------------------------ 里程明细

    private data class Mileage(
        val daily: List<EnergyPoint>,
        val recentMileageKm: Double?,
        val totalMileageKm: Double?,
        val cumulativeEnergyKwh: Double?,
        val deliveryDays: Int?,
    )

    /** 一天的原始行：里程必有。 */
    private data class DayRow(val day: String, val km: Double)

    /**
     * `mileage/energy/detail`：`data.detail[]` 每行是 `{day, accumulatedMileage}`。
     *
     * 只取最近 8 行、展示最近 7 行（与官方 App 一致）：接口带 7 天窗口时这是完整的 7 天，
     * 不带窗口（提车至今回退）时则退化为"最近 7 个有数据的日子"，仍然比整段历史更贴近当下。
     */
    private fun parseMileage(response: JSONObject): Mileage? {
        val data = response.optJSONObject("data") ?: return null
        val rows = ArrayList<DayRow>()
        val detail = optArray(data, "detail", "details")
        if (detail != null) {
            for (index in 0 until detail.length()) {
                val item = detail.optJSONObject(index) ?: continue
                val day = item.text("day") ?: continue
                val km = number(item.opt("accumulatedMileage"))?.takeIf { it >= 0.0 } ?: continue
                rows += DayRow(day, km)
            }
        }
        // 服务端不保证按 day 升序；先按日期排序再取最近 7 天，
        // 否则“近 7 天里程”会变成“响应里最后 7 行”的任意窗口。
        val sortedRows = rows.sortedBy { it.day }
        val displayed = sortedRows.takeLast(RECENT_MILEAGE_ROWS)
        return Mileage(
            daily = displayed.map { EnergyPoint(it.day, it.km) },
            recentMileageKm = displayed.takeIf { it.isNotEmpty() }?.sumOf { it.km },
            totalMileageKm = numberAt(data, "totalmileage", "totalMileage"),
            cumulativeEnergyKwh = numberAt(data, "totalEnergy", "totalenergy"),
            deliveryDays = integer(optAt(data, "deliveryDays", "deliverydays")),
        )
    }

    // ------------------------------------------------------------ 周能耗与排行

    private data class Weekly(val overallConsumption: Double?)

    /** `getLastNweeks100kmECAndRank`：`data.rankResult.hundredKmEC`。 */
    private fun parseWeekly(response: JSONObject): Weekly? {
        val data = response.optJSONObject("data") ?: return null
        val rank = optObject(data, "rankResult", "rankresult")
        val overall = number(rank?.opt("hundredKmEC"))?.takeIf { it > 0.0 }
        if (overall == null) return null
        return Weekly(overall)
    }

    // ------------------------------------------------------------ 工具

    /** 宽容一点的数值解析：`"6105 km"`、`"771 kWh"` 都能读成 6105 / 771；负数与脏值直接丢弃。 */
    private fun number(value: Any?): Double? {
        if (value == null || value == JSONObject.NULL) return null
        val text = value.toString().replace(",", "")
        val parsed = NUMBER.find(text)?.value?.toDoubleOrNull() ?: return null
        return parsed.takeIf { it.isFinite() && it >= 0.0 && it < MAX_VALUE }
    }

    private fun integer(value: Any?): Int? {
        val parsed = number(value) ?: return null
        if (parsed > Int.MAX_VALUE || parsed % 1.0 != 0.0) return null
        return parsed.toInt()
    }

    /** 同一字段在文档与实测里出现过大小写变体，这里按优先级取第一个存在的键。 */
    private fun optAt(node: JSONObject, vararg keys: String): Any? = keys.firstNotNullOfOrNull { key -> node.opt(key)?.takeIf { it != JSONObject.NULL } }

    private fun numberAt(node: JSONObject, vararg keys: String): Double? = number(optAt(node, *keys))

    private fun optObject(node: JSONObject, vararg keys: String): JSONObject? = keys.firstNotNullOfOrNull { key -> node.optJSONObject(key) }

    private fun optArray(node: JSONObject, vararg keys: String): JSONArray? = keys.firstNotNullOfOrNull { key -> node.optJSONArray(key) }
}
