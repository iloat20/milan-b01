package com.milan.b01.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Locale

/** 趋势图上的一个点：`label` 是日期/周次，`value` 是 kWh、km 或 kWh/100km。 */
data class EnergyPoint(val label: String, val value: Double, val endLabel: String? = null)

/** 能耗构成的一段。`kind` 决定它在界面上是驱动、空调还是停车/待机。 */
data class EnergySlice(
    val label: String,
    val value: Double,
    val kind: EnergySliceKind = EnergySliceKind.OTHER,
)

/**
 * 三段构成的固定语义，界面不再靠中文字符串猜哪一段是驱动。
 *
 * 这里的值是**上周该部分的用电量（kWh）**，不是百公里电耗；界面不能把它叫成“电耗”，
 * 否则用户会把“驱动用电 52.6 kWh”读成“52.6 kWh/100km”。
 */
enum class EnergySliceKind(val displayLabel: String) {
    DRIVE("驱动"),
    AC("空调"),
    OTHER("停车/哨兵"),
}

/**
 * 上周构成的原始三段，单位 kWh。
 *
 * 为什么单独建模而不是只留 [EnergySlice]：界面需要回答"这周整车用了多少电"，
 * 这个数字必须由驱动 + 空调 + 其他相加得出；若只画三根条，用户仍要自己加。
 * 三个字段都可能独立缺失——缺一个就不能声称"整车用电完整"。
 */
data class EnergyBreakdown(
    val driveKwh: Double? = null,
    val acKwh: Double? = null,
    val otherKwh: Double? = null,
) {
    val hasAny: Boolean
        get() = driveKwh != null || acKwh != null || otherKwh != null

    /** 有附件侧字段（空调/其他），才可能把"整车"与"驱动"拆开。 */
    val hasAccessoryBreakdown: Boolean
        get() = acKwh != null || otherKwh != null

    /** 整车合计 = 驱动 + 空调 + 停车/哨兵等待机；缺任一段时为 null，不拿部分和冒充全量。 */
    val totalKwh: Double?
        get() {
            if (driveKwh == null || acKwh == null || otherKwh == null) return null
            return driveKwh + acKwh + otherKwh
        }

    /** 附件侧合计 = 空调 + 其他；只有驱动字段时为 null。 */
    val accessoryKwh: Double?
        get() {
            if (!hasAccessoryBreakdown) return null
            return (acKwh ?: 0.0) + (otherKwh ?: 0.0)
        }

    fun toSlices(): List<EnergySlice> = listOfNotNull(
        driveKwh?.let { EnergySlice(EnergySliceKind.DRIVE.displayLabel, it, EnergySliceKind.DRIVE) },
        acKwh?.let { EnergySlice(EnergySliceKind.AC.displayLabel, it, EnergySliceKind.AC) },
        otherKwh?.let { EnergySlice(EnergySliceKind.OTHER.displayLabel, it, EnergySliceKind.OTHER) },
    )
}

/**
 * 能耗看板数据。每个字段只有一个来源，且都是 leapauto 已验证过的接口契约：
 *
 * - 综合能耗 / 近 6 周趋势 / 排名 ← `getLastNweeks100kmECAndRank`
 * - 近 7 天里程 / 累计能耗 / 总里程 / 提车天数 ← `mileage/energy/detail`
 * - 上周构成 ← `getLastweekEC`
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
    /**
     * 当天（车端时区 Asia/Shanghai）的里程；车端当天没有这一行时为 null。
     *
     * 只认 `detail[]` 里 `day == 今天` 的那一行，不按"最后一行"猜：接口回退到提车至今时，
     * 最后一行不一定是今天。当天还没结束时这个值只代表"截至这次刷新"。
     */
    val todayMileageKm: Double? = null,
    /**
     * 当天能耗（kWh）：车端逐日能耗字段优先，其次用当天云端行程的能耗合计。
     *
     * 两者都没有时保持 null——绝不按"SOC 差 × 电池容量"反推，容量不是接口字段。
     */
    val todayEnergyKwh: Double? = null,
    /** 近 6 周百公里能耗，`label`/`endLabel` 为 `weekStart`/`weekEnd`。 */
    val weeklyTrend: List<EnergyPoint> = emptyList(),
    /** 上周能耗构成（驱动/空调/停车等待机）。 */
    val composition: List<EnergySlice> = emptyList(),
    /** 上周构成的原始三段；用于计算驱动/整车两个层级，不依赖 [composition] 的标签。 */
    val breakdown: EnergyBreakdown = EnergyBreakdown(),
    /** 周能耗排行，保留服务端原始文案（可能是 "31%" 这类百分比）。 */
    val rankLabel: String? = null,
    /**
     * 云端逐段行程（最多最近 30 段，按开始时间倒序）。
     *
     * 只用于可直接证实的驾驶摘要（行程均速、最高车速）；急加速/急刹/怠速需要
     * 连续车速/档位采样，云端逐段记录里没有，不能由这些字段推算。
     */
    val serverTrips: List<ServerTrip> = emptyList(),
    val capturedAtMs: Long = 0L,
    val rawFields: List<Pair<String, String>> = emptyList(),
) {
    val isEmpty: Boolean
        get() = averageConsumption == null &&
            cumulativeEnergyKwh == null &&
            totalMileageKm == null &&
            deliveryDays == null &&
            recentMileageKm == null &&
            todayMileageKm == null &&
            todayEnergyKwh == null &&
            mileageTrend.isEmpty() &&
            weeklyTrend.isEmpty() &&
            composition.isEmpty() &&
            rankLabel.isNullOrBlank() &&
            !breakdown.hasAny

    /** 是否有任何可展示的车端数据；只有逐段行程时也算有，不能整页判空。 */
    val hasAnyData: Boolean
        get() = !isEmpty || serverTrips.isNotEmpty()

    /** 是否有可进入“车辆累计”卡的数字；只有构成或逐段行程时，不摆一排 “—”。 */
    val hasVehicleTotals: Boolean
        get() = totalMileageKm != null ||
            cumulativeEnergyKwh != null ||
            deliveryDays != null ||
            !rankLabel.isNullOrBlank()

    val compositionTotal: Double
        get() = composition.sumOf { it.value }

    /** 上周驱动用电（kWh）；服务端没给就是 null。 */
    val driveEnergyKwh: Double? get() = breakdown.driveKwh

    /** 上周整车用电（kWh）= 驱动 + 空调 + 停车/哨兵等待机；缺段时 null。 */
    val wholeVehicleEnergyKwh: Double? get() = breakdown.totalKwh

    /** 上周附件侧用电（kWh）= 空调 + 其他；只有驱动字段时 null。 */
    val accessoryEnergyKwh: Double? get() = breakdown.accessoryKwh

    /** 上周停车/哨兵等待机（“其他”项，kWh）；服务端没有再细分。 */
    val parkingAndStandbyKwh: Double? get() = breakdown.otherKwh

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
 * 三个能耗接口的解析器。
 *
 * 只认已验证的字段名与结构；字段缺失就是 null，绝不用"同名近似字段"顶上。
 * 这样界面上每个数字都能追到一个确定的接口字段。
 */
object EnergyParser {

    /** 近 7 天里程接口固定展示最近 7 个**日期**。 */
    private const val RECENT_MILEAGE_ROWS = 7

    /** 数值上限：超过这个量级一定是脏数据（时间戳、ID 之类混进了数值字段）。 */
    private const val MAX_VALUE = 1e12

    /**
     * 原始字段折叠区的遍历上限。
     *
     * 界面最多展示 60 条；接口回退到“提车至今”时 `detail[]` 可能有上千行，
     * 先全量摊平再 `take(60)` 会为了不展示的尾部数据走完整棵树。
     */
    private const val RAW_SCAN_LIMIT = 120

    /** 驾驶摘要只取最近若干段云端行程；3 年回退明细可能很长，不让 UI 持有整段历史。 */
    private const val MAX_SERVER_TRIPS = 200

    /** 每个数值字段都新建 Regex 会反复编译同一个模式；数据页一次刷新要解析几十个值。 */
    private val NUMBER = Regex("-?\\d+(?:\\.\\d+)?")

    private val protocolKeys = setOf("result", "code", "msg", "message", "success", "status", "error")

    private val sensitiveKey = Regex(
        "(token|cookie|authorization|password|secret|sign|device|imei|vin|phone|mobile|account|longitude|latitude|address|location)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 合并三份响应。任何一份为 null 表示该请求失败，其余字段照常可用。
     *
     * @param nowMs 时间基准；只用于 `capturedAtMs`，解析本身不读系统时间。
     */
    fun parse(
        recentMileage: JSONObject? = null,
        weekly: JSONObject? = null,
        composition: JSONObject? = null,
        nowMs: Long = System.currentTimeMillis(),
        vin: String = "",
        tripsOverride: List<ServerTrip>? = null,
    ): EnergyReport {
        val mileage = recentMileage?.let { parseMileage(it, nowMs) }
        val week = weekly?.let(::parseWeekly)
        val breakdown = composition?.let(::parseComposition) ?: EnergyBreakdown()
        // 逐段行程可能来自另一个窗口（近 7 天只给逐日里程时，调用方会去历史窗口取一段），
        // 由调用方覆盖，避免把两份响应强行拼成一份 JSON。
        val trips = tripsOverride?.take(MAX_SERVER_TRIPS)
            ?: recentMileage
                ?.let { ServerTripParser.parseEnergyDetail(it, vin) }
                .orEmpty()
                .take(MAX_SERVER_TRIPS)
        // 今日能耗兜底：车端没给逐日能耗字段时，用当天云端行程的能耗合计。
        // 当天任何一段行程缺电量都不合计——partial sum 会显示成"今天只用了 3 kWh"。
        val today = todayIso(nowMs)
        val todayTripEnergy = trips.filter { it.startMs in todayRangeMs(nowMs) }
            .takeIf { rows -> rows.isNotEmpty() && rows.all { it.energyKwh != null } }
            ?.sumOf { it.energyKwh ?: 0.0 }

        val raw = ArrayList<Pair<String, String>>()
        for (payload in listOfNotNull(recentMileage, weekly, composition)) {
            flatten(payload, "", raw, RAW_SCAN_LIMIT)
            if (raw.size >= RAW_SCAN_LIMIT) break
        }

        return EnergyReport(
            averageConsumption = week?.overallConsumption,
            cumulativeEnergyKwh = mileage?.cumulativeEnergyKwh,
            totalMileageKm = mileage?.totalMileageKm,
            deliveryDays = mileage?.deliveryDays,
            recentMileageKm = mileage?.recentMileageKm,
            mileageTrend = mileage?.daily.orEmpty(),
            todayMileageKm = mileage?.todayMileageKm,
            todayEnergyKwh = mileage?.todayEnergyKwh ?: todayTripEnergy,
            weeklyTrend = week?.weekly.orEmpty(),
            composition = breakdown.toSlices(),
            breakdown = breakdown,
            rankLabel = week?.rankLabel,
            serverTrips = trips,
            capturedAtMs = nowMs,
            rawFields = raw
                .filter { (path, value) -> value.isNotBlank() && lastKey(path).isNotEmpty() }
                .filterNot { (path, _) -> lastKey(path) in protocolKeys }
                .filterNot { (path, _) -> sensitiveKey.containsMatchIn(lastKey(path)) }
                .map { (path, value) -> lastKey(path) to value }
                .distinctBy { it.first }
                .take(60),
        )
    }

    // ------------------------------------------------------------ 里程明细

    private data class Mileage(
        val daily: List<EnergyPoint>,
        val recentMileageKm: Double?,
        val totalMileageKm: Double?,
        val cumulativeEnergyKwh: Double?,
        val deliveryDays: Int?,
        val todayMileageKm: Double? = null,
        val todayEnergyKwh: Double? = null,
    )

    /** 一天的原始行：里程必有，逐日能耗是可选字段（服务端不一定返回）。 */
    private data class DayRow(val day: String, val km: Double, val energyKwh: Double?)

    /**
     * `mileage/energy/detail`：`data.detail[]` 每行是 `{day, accumulatedMileage}`。
     *
     * 只取最近 8 行、展示最近 7 行（与官方 App 一致）：接口带 7 天窗口时这是完整的 7 天，
     * 不带窗口（提车至今回退）时则退化为"最近 7 个有数据的日子"，仍然比整段历史更贴近当下。
     *
     * `day == 今天` 的那一行单独取出来做"当天里程/能耗"，只认日期相等，不按"最后一行"猜。
     */
    private fun parseMileage(response: JSONObject, nowMs: Long): Mileage? {
        val data = response.optJSONObject("data") ?: return null
        val rows = ArrayList<DayRow>()
        val detail = optArray(data, "detail", "details")
        if (detail != null) {
            for (index in 0 until detail.length()) {
                val item = detail.optJSONObject(index) ?: continue
                val day = item.opt("day")
                    ?.takeIf { it != JSONObject.NULL }
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: continue
                val km = number(item.opt("accumulatedMileage"))?.takeIf { it >= 0.0 } ?: continue
                // 逐日能耗：实测/文档都没确认字段名，这里按已知变体宽容读取；
                // 缺就是 null，不拿"相邻两天相减"之类的推算补位。
                val energy = listOf(
                    "accumulatedEnergy", "totalEnergy", "dayEnergy", "energy",
                    "accumulatedElectricity", "electricityConsumption",
                ).firstNotNullOfOrNull { key ->
                    item.opt(key)?.takeIf { it != JSONObject.NULL }?.let(::number)?.takeIf { it >= 0.0 }
                }
                rows += DayRow(day, km, energy)
            }
        }
        // 服务端不保证按 day 升序；先按日期排序再取最近 7 天，
        // 否则“近 7 天里程”会变成“响应里最后 7 行”的任意窗口。
        val sortedRows = rows.sortedBy { it.day }
        val displayed = sortedRows.takeLast(RECENT_MILEAGE_ROWS)
        val todayRow = sortedRows.firstOrNull { it.day == todayIso(nowMs) }
        return Mileage(
            daily = displayed.map { EnergyPoint(it.day, it.km) },
            recentMileageKm = displayed.takeIf { it.isNotEmpty() }?.sumOf { it.km },
            totalMileageKm = numberAt(data, "totalmileage", "totalMileage"),
            cumulativeEnergyKwh = numberAt(data, "totalEnergy", "totalenergy"),
            deliveryDays = integer(optAt(data, "deliveryDays", "deliverydays")),
            todayMileageKm = todayRow?.km,
            todayEnergyKwh = todayRow?.energyKwh,
        )
    }

    // ------------------------------------------------------------ 周能耗与排行

    private data class Weekly(
        val overallConsumption: Double?,
        val rankLabel: String?,
        val weekly: List<EnergyPoint>,
    )

    /** `getLastNweeks100kmECAndRank`：`data.rankResult` + `data.weeklyEC[]`。 */
    private fun parseWeekly(response: JSONObject): Weekly? {
        val data = response.optJSONObject("data") ?: return null
        val rank = optObject(data, "rankResult", "rankresult")
        val overall = number(rank?.opt("hundredKmEC"))?.takeIf { it > 0.0 }
        val rankLabel = rank?.opt("rank")
            ?.takeIf { it != JSONObject.NULL }
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val weekly = ArrayList<EnergyPoint>()
        val array = optArray(data, "weeklyEC", "weeklyEc")
        if (array != null) {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val start = item.opt("weekStart")
                    ?.takeIf { it != JSONObject.NULL }
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: continue
                val value = number(item.opt("hundredKmEC"))?.takeIf { it >= 0.0 } ?: continue
                val end = item.opt("weekEnd")
                    ?.takeIf { it != JSONObject.NULL }
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                weekly += EnergyPoint(start, value, end)
            }
        }
        if (overall == null && rankLabel == null && weekly.isEmpty()) return null
        // weekStart 是 ISO 日期，按字符串排序即可；不能拿“响应顺序”当时间顺序。
        return Weekly(overall, rankLabel, weekly.sortedBy { it.label }.takeLast(52))
    }

    // ------------------------------------------------------------ 上周构成

    /** `getLastweekEC`：`data.driverEC` / `acEC` / `otherEC`，单位 kWh。三段独立缺失。 */
    private fun parseComposition(response: JSONObject): EnergyBreakdown {
        val data = response.optJSONObject("data") ?: return EnergyBreakdown()
        return EnergyBreakdown(
            driveKwh = number(data.opt("driverEC"))?.takeIf { it >= 0.0 },
            acKwh = number(data.opt("acEC"))?.takeIf { it >= 0.0 },
            otherKwh = number(data.opt("otherEC"))?.takeIf { it >= 0.0 },
        )
    }

    // ------------------------------------------------------------ 工具

    /** 车端统计用的自然日：按站点时区（Asia/Shanghai）算，不跟随手机时区。 */
    private fun todayIso(nowMs: Long): String =
        Instant.ofEpochMilli(nowMs).atZone(DrivingRecordRange.siteZone).toLocalDate().toString()

    /** 当天 00:00（含）到次日 00:00（不含）的毫秒区间；用于挑出"今天的行程"。 */
    private fun todayRangeMs(nowMs: Long): LongRange {
        val zone = DrivingRecordRange.siteZone
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val begin = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return begin until end
    }

    /** 递归摊平响应，只保留标量；达到 [limit] 后停止，避免为了折叠区遍历整段历史。 */
    private fun flatten(
        value: Any?,
        path: String,
        out: MutableList<Pair<String, String>>,
        limit: Int,
    ) {
        if (out.size >= limit) return
        when (value) {
            is JSONObject -> {
                val keys = value.keys()
                while (keys.hasNext()) {
                    if (out.size >= limit) return
                    val key = keys.next()
                    flatten(value.opt(key), "$path/$key", out, limit)
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                if (out.size >= limit) return
                flatten(value.opt(index), "$path[]", out, limit)
            }
            is String -> if (value.isNotBlank()) out += path to value
            is Number -> out += path to value.toString()
            is Boolean -> out += path to value.toString()
            else -> Unit
        }
    }

    private fun lastKey(path: String): String =
        path.substringAfterLast('/').lowercase(Locale.US).filter { it.isLetterOrDigit() }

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
    private fun optAt(node: JSONObject, vararg keys: String): Any? =
        keys.firstNotNullOfOrNull { key -> node.opt(key)?.takeIf { it != JSONObject.NULL } }

    private fun numberAt(node: JSONObject, vararg keys: String): Double? = number(optAt(node, *keys))

    private fun optObject(node: JSONObject, vararg keys: String): JSONObject? =
        keys.firstNotNullOfOrNull { key -> node.optJSONObject(key) }

    private fun optArray(node: JSONObject, vararg keys: String): JSONArray? =
        keys.firstNotNullOfOrNull { key -> node.optJSONArray(key) }
}
