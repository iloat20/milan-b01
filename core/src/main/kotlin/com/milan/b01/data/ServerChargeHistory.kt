package com.milan.b01.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** 服务端充电记录的充电类型；接口用 `chargeType` 的 1/2 区分交流慢充与直流快充。 */
enum class ServerChargeKind(val label: String) {
    AC("慢充"),
    DC("快充"),
    UNKNOWN("充电"),
}

/**
 * 零跑服务端的一条完整充电记录。
 *
 * 与本地 [ChargeSession] 分开建模：服务端只返回起止时间、电量、充电类型与起点坐标，
 * **不返回起止 SOC**。硬塞进 [ChargeSession] 会凭空补出 `0% → 0%`，所以这里只保留服务端
 * 真有的字段，界面也不会画 SOC 区间。
 */
data class ServerChargeSession(
    val vin: String,
    val startMs: Long,
    val endMs: Long,
    val energyKwh: Double,
    val kind: ServerChargeKind = ServerChargeKind.UNKNOWN,
    val longitude: Double? = null,
    val latitude: Double? = null,
    val zone: String? = null,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)

    /** 平均功率；时长为 0 或电量非正时没有意义，返回 null。 */
    val averageKw: Double?
        get() {
            val hours = durationMs / 3_600_000.0
            if (hours < 1.0 / 60.0 || energyKwh <= 0.0) return null
            return (energyKwh / hours).takeIf { it.isFinite() && it <= 500.0 }
        }
}

/**
 * 充电/行程历史查询窗口。
 *
 * 充电接口按 `YYYY-MM-DD` + `timeZone` 解释窗口；行程接口按 **epoch 秒**
 * 的起止时间解释窗口（零点到当天 23:59:59）。两者都取 `days` 个自然日
 * （含今天），与界面“近 30 天”一致。
 */
data class ChargeHistoryWindow(
    val startDate: String,
    val endDate: String,
    val timeZone: String,
    val startEpochSec: Long,
    val endEpochSec: Long,
) {
    companion object {
        private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

        fun of(nowMs: Long, days: Int, zone: ZoneId = DrivingRecordRange.siteZone): ChargeHistoryWindow {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val span = days.coerceIn(1, 365)
            val start = today.minusDays((span - 1).toLong())
            val offset = zone.rules.getOffset(Instant.ofEpochMilli(nowMs))
            return ChargeHistoryWindow(
                startDate = DATE.format(start),
                endDate = DATE.format(today),
                timeZone = gmtLabel(offset),
                startEpochSec = start.atStartOfDay(zone).toEpochSecond(),
                endEpochSec = today.plusDays(1).atStartOfDay(zone).toEpochSecond() - 1,
            )
        }

        /** `ZoneOffset` → `GMT+08:00`（服务端要求带冒号的固定偏移）。 */
        fun gmtLabel(offset: ZoneOffset): String {
            val seconds = offset.totalSeconds
            val sign = if (seconds >= 0) "+" else "-"
            val absolute = abs(seconds)
            val hours = absolute / 3600
            val minutes = (absolute % 3600) / 60
            return String.format(Locale.US, "GMT%s%02d:%02d", sign, hours, minutes)
        }
    }
}

/**
 * 解析 `POST /carownerservice/charge/daily/detail/page` 的响应。
 *
 * 真实响应形如：
 * ```json
 * {"result":"0","data":{"list":[{"chargeGunStartTs":1699999999000,
 *   "chargeGunEndTs":1700003599000,"chargeType":"2","chargeInEnergy":31.2}]}}
 * ```
 * 字段缺失或时间不成立的行直接丢弃，避免把半条记录画成一次充电。
 */
object ServerChargeParser {

    fun parse(response: JSONObject, vin: String): List<ServerChargeSession> {
        val data = response.opt("data") ?: return emptyList()
        val list = when (data) {
            is JSONArray -> data
            is JSONObject -> firstArray(data, "list", "records", "rows", "detail")
            else -> null
        } ?: return emptyList()

        return buildList {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val record = parseItem(item, vin) ?: continue
                add(record)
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

    private fun parseItem(item: JSONObject, vin: String): ServerChargeSession? {
        val start = epochMs(item.opt("chargeGunStartTs")) ?: return null
        val end = epochMs(item.opt("chargeGunEndTs")) ?: return null
        if (start <= 0L || end <= start) return null
        // 电量字段缺失时不要默认 0：那会把一条坏记录画成“充了 0 kWh”。
        if (!item.has("chargeInEnergy") || item.isNull("chargeInEnergy")) return null
        val energy = number(item.opt("chargeInEnergy")) ?: return null
        if (!energy.isFinite() || energy < 0.0) return null
        return ServerChargeSession(
            vin = vin,
            startMs = start,
            endMs = end,
            energyKwh = energy,
            kind = kind(item.opt("chargeType")),
            longitude = number(item.opt("chargeStartLongitude"))?.takeIf { it in -180.0..180.0 },
            latitude = number(item.opt("chargeStartLatitude"))?.takeIf { it in -90.0..90.0 },
            zone = item.optString("zone").takeIf { it.isNotBlank() },
        )
    }

    private fun kind(value: Any?): ServerChargeKind = when (value?.toString()?.trim()) {
        "1", "AC", "ac" -> ServerChargeKind.AC
        "2", "DC", "dc" -> ServerChargeKind.DC
        else -> ServerChargeKind.UNKNOWN
    }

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
