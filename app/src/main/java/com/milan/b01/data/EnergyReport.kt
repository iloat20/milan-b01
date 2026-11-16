package com.milan.b01.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** 趋势图上的一点：label 通常是日期/周次，value 是 kWh 或 km。 */
data class EnergyPoint(val label: String, val value: Double)

/** 能耗构成的一段（行车/空调/其他）。 */
data class EnergySlice(val label: String, val value: Double)

/**
 * 能耗看板数据。
 *
 * 服务端没有公开稳定字段表，因此解析采取"别名 + 保守"策略：只提升可确认的字段，
 * 其余原始标量保留在 [rawFields] 里，宁可少显示也不编造单位。
 */
data class EnergyReport(
    val averageConsumption: Double? = null,
    val cumulativeEnergyKwh: Double? = null,
    val totalMileageKm: Double? = null,
    val recentMileageKm: Double? = null,
    val weekTrend: List<EnergyPoint> = emptyList(),
    val composition: List<EnergySlice> = emptyList(),
    val rankLabel: String? = null,
    val capturedAtMs: Long = 0L,
    val rawFields: List<Pair<String, String>> = emptyList(),
) {
    val isEmpty: Boolean
        get() = averageConsumption == null &&
            cumulativeEnergyKwh == null &&
            totalMileageKm == null &&
            recentMileageKm == null &&
            weekTrend.isEmpty() &&
            composition.isEmpty()

    val compositionTotal: Double
        get() = composition.sumOf { it.value }
}

object EnergyParser {

    private val averageKeys = setOf(
        "comprehensiveenergyconsumption",
        "overallenergyconsumption",
        "averageenergyconsumption",
        "energyconsumptionper100km",
        "energyconsumption",
        "averageec",
        "aveec",
        "ecper100km",
        "hundredkilometerenergy",
    )
    private val cumulativeKeys = setOf(
        "cumulativeenergy",
        "totalenergy",
        "totalenergyconsumption",
        "energytotal",
        "cumulativeec",
        "totalec",
    )
    private val totalMileageKeys = setOf(
        "totalmileage", "totalmile", "mileagetotal", "totaldrivingmileage", "totaldistance",
    )
    private val recentMileageKeys = setOf(
        "recentmileage", "recentdrivingmileage", "recentdistance", "mileagerecent",
    )
    private val rankKeys = setOf("rank", "ranking", "rankstr", "rankvalue", "weekrank", "rankdesc")

    private val labelKeys = listOf(
        "day", "date", "week", "weekstart", "begintime", "beginTime", "startdate", "start",
        "label", "name", "title", "x",
    )
    private val valueKeys = listOf(
        "value", "energy", "ec", "consumption", "mileage", "accumulatedmileage",
        "accumulatedMileage", "totalmileage", "count", "y",
    )
    private val compositionLabelKeys = listOf(
        "label", "name", "type", "ecType", "ectype", "itemName", "item", "key", "category",
    )
    private val compositionValueKeys = listOf(
        "value", "energy", "ec", "consumption", "amount", "percent", "ratio", "power",
    )

    fun parse(
        detail: JSONObject?,
        composition: JSONObject? = null,
        rank: JSONObject? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): EnergyReport {
        val detailLeaves = ArrayList<Pair<String, String>>()
        detail?.let { flatten(it, "", detailLeaves) }

        val compositionLeaves = ArrayList<Pair<String, String>>()
        composition?.let { flatten(it, "", compositionLeaves) }

        val trend = findPoints(detail) { path -> prefersTrend(path) }
        val slices = findSlices(composition) { path -> prefersComposition(path) }
            .ifEmpty { findSlices(detail) { path -> prefersComposition(path) } }

        val rankLabel = rankLeavesLabel(rank)

        return EnergyReport(
            averageConsumption = number(detailLeaves, averageKeys),
            cumulativeEnergyKwh = number(detailLeaves, cumulativeKeys),
            totalMileageKm = number(detailLeaves, totalMileageKeys),
            recentMileageKm = number(detailLeaves, recentMileageKeys),
            weekTrend = trend,
            composition = slices,
            rankLabel = rankLabel,
            capturedAtMs = nowMs,
            rawFields = detailLeaves
                .map { lastKey(it.first) to it.second }
                .filter { (key, value) ->
                    value.isNotBlank() && key.isNotEmpty() &&
                        key !in setOf("result", "code", "msg", "message", "success", "status")
                }
                .distinctBy { it.first }
                .take(60),
        )
    }

    // ------------------------------------------------------------ 标量

    private fun flatten(value: Any?, path: String, out: MutableList<Pair<String, String>>) {
        when (value) {
            is JSONObject -> value.keys().forEach { key -> flatten(value.opt(key), "$path/$key", out) }
            is JSONArray -> (0 until value.length()).forEach { index ->
                flatten(value.opt(index), "$path[]", out)
            }
            is String -> if (value.isNotBlank()) out += path to value
            is Number -> out += path to value.toString()
            is Boolean -> out += path to value.toString()
            else -> Unit
        }
    }

    private fun number(leaves: List<Pair<String, String>>, keys: Set<String>): Double? =
        leaves.firstOrNull { (path, value) -> lastKey(path) in keys && value.toDoubleOrNull() != null }
            ?.second
            ?.toDoubleOrNull()

    private fun lastKey(path: String): String =
        path.substringAfterLast('/').lowercase(Locale.US).filter { it.isLetterOrDigit() }

    private fun rankLeavesLabel(rank: JSONObject?): String? {
        if (rank == null) return null
        val leaves = ArrayList<Pair<String, String>>()
        flatten(rank, "", leaves)
        val hit = leaves.firstOrNull { (path, _) -> lastKey(path) in rankKeys } ?: return null
        val raw = hit.second.trim()
        if (raw.isEmpty()) return null
        return raw.toDoubleOrNull()?.let { "第 ${it.toInt()} 名" } ?: raw
    }

    // ------------------------------------------------------------ 数组

    private fun prefersTrend(path: String): Boolean {
        val p = path.lowercase(Locale.US)
        return p.contains("trend") || p.contains("week") || p.contains("detail") ||
            p.contains("energy") || p.contains("mileage") || p.contains("list")
    }

    private fun prefersComposition(path: String): Boolean {
        val p = path.lowercase(Locale.US)
        return p.contains("composition") || p.contains("breakdown") || p.contains("component") ||
            p.contains("ec") || p.contains("energy") || p.contains("list") || p.contains("detail")
    }

    private fun findPoints(root: Any?, prefer: (String) -> Boolean): List<EnergyPoint> {
        val found = ArrayList<Pair<Int, List<EnergyPoint>>>()
        fun walk(value: Any?, path: String) {
            when (value) {
                is JSONArray -> {
                    val points = toPoints(value)
                    if (points.isNotEmpty()) {
                        val score = points.size + if (prefer(path)) 100 else 0
                        found += score to points
                    }
                    (0 until value.length()).forEach { walk(value.opt(it), "$path[]") }
                }
                is JSONObject -> value.keys().forEach { key -> walk(value.opt(key), "$path/$key") }
                else -> Unit
            }
        }
        walk(root, "")
        return found.maxByOrNull { it.first }?.second.orEmpty().take(8)
    }

    private fun toPoints(array: JSONArray): List<EnergyPoint> {
        val out = ArrayList<EnergyPoint>()
        for (index in 0 until array.length()) {
            val item = array.opt(index) as? JSONObject ?: continue
            val label = labelKeys.firstNotNullOfOrNull { key ->
                (item.opt(key) as? String)?.takeIf { it.isNotBlank() }
            } ?: continue
            val value = valueKeys.firstNotNullOfOrNull { key ->
                (item.opt(key) as? Number)?.toDouble()
                    ?: (item.opt(key) as? String)?.toDoubleOrNull()
            } ?: continue
            out += EnergyPoint(shortLabel(label), value)
        }
        return out
    }

    private fun findSlices(root: Any?, prefer: (String) -> Boolean): List<EnergySlice> {
        val found = ArrayList<Pair<Int, List<EnergySlice>>>()
        fun walk(value: Any?, path: String) {
            when (value) {
                is JSONArray -> {
                    val slices = toSlices(value)
                    if (slices.isNotEmpty()) {
                        found += (slices.size + if (prefer(path)) 100 else 0) to slices
                    }
                    (0 until value.length()).forEach { walk(value.opt(it), "$path[]") }
                }
                is JSONObject -> {
                    val fromObject = objectSlices(value)
                    if (fromObject.isNotEmpty()) {
                        found += (fromObject.size + if (prefer(path)) 100 else 0) to fromObject
                    }
                    value.keys().forEach { key -> walk(value.opt(key), "$path/$key") }
                }
                else -> Unit
            }
        }
        walk(root, "")
        return found.maxByOrNull { it.first }?.second.orEmpty()
    }

    private fun toSlices(array: JSONArray): List<EnergySlice> {
        val out = ArrayList<EnergySlice>()
        for (index in 0 until array.length()) {
            val item = array.opt(index) as? JSONObject ?: continue
            val label = compositionLabelKeys.firstNotNullOfOrNull { key ->
                (item.opt(key) as? String)?.takeIf { it.isNotBlank() }
            } ?: continue
            val value = compositionValueKeys.firstNotNullOfOrNull { key ->
                (item.opt(key) as? Number)?.toDouble()
                    ?: (item.opt(key) as? String)?.toDoubleOrNull()
            } ?: continue
            out += EnergySlice(displayLabel(label), value)
        }
        return out
    }

    /** 兼容 { "行车": 1.2, "空调": 0.4 } 这种以中文键直接给值的形态。 */
    private fun objectSlices(obj: JSONObject): List<EnergySlice> {
        val known = listOf("行车", "驾驶", "空调", "其他", "行车能耗", "空调能耗", "其他能耗")
        val out = ArrayList<EnergySlice>()
        for (key in known) {
            val raw = obj.opt(key) ?: continue
            val value = (raw as? Number)?.toDouble() ?: (raw as? String)?.toDoubleOrNull() ?: continue
            out += EnergySlice(displayLabel(key), value)
        }
        return out.distinctBy { it.label }
    }

    private fun displayLabel(raw: String): String = when (raw.trim()) {
        "驾驶", "行车", "行车能耗" -> "行车能耗"
        "空调", "空调能耗" -> "空调能耗"
        "其他", "其他能耗" -> "其他能耗"
        else -> raw.trim()
    }

    /** 2026-11-09 / 2026/11/9 09:00 之类统一压成 11/9，避免横轴挤爆。 */
    private fun shortLabel(raw: String): String {
        val text = raw.trim()
        val match = Regex("^(?:\\d{4}[-/])?(\\d{1,2})[-/](\\d{1,2})").find(text)
        if (match != null) return "${match.groupValues[1].toInt()}/${match.groupValues[2].toInt()}"
        return text.take(6)
    }
}
