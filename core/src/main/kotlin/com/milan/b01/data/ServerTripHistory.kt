package com.milan.b01.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 服务端逐段行程。
 *
 * 契约来自零跑云端 `POST /carownerservice/mileage/daily/detail/page`：
 * 真实响应里能稳定拿到的是 `routeStartTs`、`routeEndTs`、`totalMileage`、
 * `totalEnergy`、`maxSpeed` 五个字段（海外云抓包为 11 个字段，其余是 vin 等）。
 *
 * 起终点地址、起止 SOC/续航不是该接口的稳定字段；能拿到就展示，拿不到就保持 null，
 * 界面绝不按“当前车况”反推历史行程的地址或电量变化。
 */
data class ServerTrip(
    val vin: String,
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    val energyKwh: Double? = null,
    val maxSpeedKmh: Double? = null,
    val startAddress: String? = null,
    val endAddress: String? = null,
    val startSoc: Double? = null,
    val endSoc: Double? = null,
    val startRangeKm: Double? = null,
    val endRangeKm: Double? = null,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)

    /** 百公里电耗；里程为 0 或服务端没给电量时为 null。 */
    val efficiencyKwhPer100Km: Double?
        get() {
            val energy = energyKwh ?: return null
            if (distanceKm <= 0.0 || energy < 0.0) return null
            return (energy / distanceKm * 100.0).takeIf { it.isFinite() && it >= 0.0 }
        }

    val socDrop: Double?
        get() {
            val start = startSoc ?: return null
            val end = endSoc ?: return null
            return (start - end).takeIf { it >= 0.0 }
        }

    val rangeDropKm: Double?
        get() {
            val start = startRangeKm ?: return null
            val end = endRangeKm ?: return null
            return (start - end).takeIf { it >= 0.0 }
        }
}

object ServerTripParser {

    /**
     * 中国云端逐段行程：从 `mileage/energy/detail` 的逐日明细里取
     * `detail[].drivingRecordList`。
     *
     * 该接口本身已经在用（概览的近 7 天里程与累计能耗都来自它），所以不需要
     * 再打一条中国网关并不存在的 `mileage/daily/detail/page`。云端不提供逐条
     * 记录时这里返回空列表（不是错误），由界面回退到本地采样记录。
     */
    fun parseEnergyDetail(response: JSONObject, vin: String): List<ServerTrip> {
        val data = response.optJSONObject("data") ?: return emptyList()
        val found = mutableListOf<ServerTrip>()

        fun collect(value: Any?) {
            val list = when (value) {
                is JSONArray -> value
                is String -> runCatching { JSONArray(value) }.getOrNull()
                else -> null
            } ?: return
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                parseItem(item, vin)?.let(found::add)
            }
        }

        // 1) data 顶层直接带 drivingRecordList（少数聚合响应）；
        // 2) 逐日 detail[] 里每天带一段 drivingRecordList（CN 实测形状）；
        // 3) detail[] 本身可能直接就是行程（兼容旧响应）。
        collect(data.opt("drivingRecordList"))
        data.optJSONArray("detail")?.let { details ->
            for (index in 0 until details.length()) {
                val day = details.optJSONObject(index) ?: continue
                collect(day.opt("drivingRecordList"))
                parseItem(day, vin)?.let(found::add)
            }
        }
        // 4) 兼容 list/records/rows 形状。
        for (key in listOf("list", "records", "rows")) {
            collect(data.opt(key))
        }

        return found.distinctBy { it.startMs to it.endMs }
            .sortedByDescending { it.startMs }
    }

    fun parse(response: JSONObject, vin: String): List<ServerTrip> {
        val data = response.opt("data") ?: return emptyList()
        val list = when (data) {
            is JSONArray -> data
            is JSONObject -> firstArray(data, "list", "records", "rows", "detail")
            else -> null
        } ?: return emptyList()

        return buildList {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                parseItem(item, vin)?.let(::add)
            }
        }.distinctBy { it.startMs to it.endMs }
            .sortedByDescending { it.startMs }
    }

    /** 服务端分页总数；没有该字段时返回 null，由调用方按“本页是否满”决定是否续页。 */
    fun total(response: JSONObject): Int? {
        val data = response.optJSONObject("data") ?: return null
        for (key in listOf("total", "totalCount", "totalNum", "count")) {
            val value = data.opt(key) ?: continue
            val number = when (value) {
                is Number -> value.toInt()
                is String -> value.trim().toIntOrNull()
                else -> null
            } ?: continue
            if (number >= 0) return number
        }
        return null
    }

    private fun parseItem(item: JSONObject, vin: String): ServerTrip? {
        val start = epochMs(
            item.opt("routeStartTs") ?: item.opt("startTime") ?: item.opt("startTs")
                ?: item.opt("beginTime") ?: item.opt("routeStartTime"),
        ) ?: return null
        val end = epochMs(
            item.opt("routeEndTs") ?: item.opt("endTime") ?: item.opt("endTs")
                ?: item.opt("finishTime") ?: item.opt("routeEndTime"),
        ) ?: return null
        if (start <= 0L || end <= start) return null

        val distance = number(
            item.opt("totalMileage") ?: item.opt("mileage") ?: item.opt("distance")
                ?: item.opt("tripMileage") ?: item.opt("totalDistance"),
        ) ?: return null
        if (!distance.isFinite() || distance <= 0.0) return null

        return ServerTrip(
            vin = vin,
            startMs = start,
            endMs = end,
            distanceKm = distance,
            energyKwh = nonNegative(
                item.opt("totalEnergy") ?: item.opt("energy") ?: item.opt("electricityConsumption")
                    ?: item.opt("powerConsumption") ?: item.opt("totalElectricity"),
            ),
            maxSpeedKmh = nonNegative(
                item.opt("maxSpeed") ?: item.opt("maxVelocity") ?: item.opt("maxSpeedKmh"),
            ),
            startAddress = text(
                item, "startAddress", "routeStartAddress", "startPlace", "startAddressName", "beginAddress",
            ),
            endAddress = text(
                item, "endAddress", "routeEndAddress", "endPlace", "endAddressName", "finishAddress",
            ),
            startSoc = percent(
                item.opt("startSoc") ?: item.opt("socStart") ?: item.opt("startSocPercent")
                    ?: item.opt("beginSoc"),
            ),
            endSoc = percent(
                item.opt("endSoc") ?: item.opt("socEnd") ?: item.opt("endSocPercent")
                    ?: item.opt("finishSoc"),
            ),
            startRangeKm = nonNegative(
                item.opt("startRange") ?: item.opt("startRangeKm") ?: item.opt("startExpectedMileage")
                    ?: item.opt("beginRange"),
            ),
            endRangeKm = nonNegative(
                item.opt("endRange") ?: item.opt("endRangeKm") ?: item.opt("endExpectedMileage")
                    ?: item.opt("finishRange"),
            ),
        )
    }

    private fun text(item: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            val value = item.optString(key).trim()
            if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) return value
        }
        return null
    }

    private fun percent(value: Any?): Double? = nonNegative(value)?.takeIf { it <= 100.0 }

    private fun nonNegative(value: Any?): Double? =
        number(value)?.takeIf { it.isFinite() && it >= 0.0 }

    /** 文档用毫秒；兼容偶发的秒级时间戳，避免把 1970 年画到界面上。 */
    private fun epochMs(value: Any?): Long? {
        val raw = number(value) ?: return null
        val ms = if (raw >= 1_000_000_000.0 && raw <= 99_999_999_999.0) raw * 1000.0 else raw
        return ms.toLong().takeIf { it > 0L }
    }

    private fun number(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }

    private fun firstArray(data: JSONObject, vararg keys: String): JSONArray? {
        for (key in keys) {
            val value = data.opt(key)
            if (value is JSONArray) return value
        }
        return null
    }
}
