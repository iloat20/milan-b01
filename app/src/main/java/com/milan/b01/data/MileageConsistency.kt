package com.milan.b01.data

import java.util.Locale
import kotlin.math.abs

/**
 * 里程数字的来源口径。
 *
 * 页面上每个里程/能耗数字都必须能回答"这是哪来的、从什么时候开始算的"，
 * 否则 App 端与车端一旦分叉，用户只能自己拿两个界面对着猜。
 */
enum class MileageCaliber(val label: String) {
    /** 车况遥测里的 `totalMileage`，代表车端当前总里程。 */
    VEHICLE_ODOMETER("车端总里程"),

    /** 服务端里程明细里的 `data.totalmileage`，代表接口侧的累计里程。 */
    SERVER_TOTAL("服务端总里程"),
}

/** 两处总里程的比对结论。 */
enum class MileageAlignment {
    /** 两次取数足够接近，且差值在容差内。 */
    CONSISTENT,

    /** 两次取数足够接近，但差值超出容差——必须显式告知，不能静默选择其中一个。 */
    DIVERGENT,

    /** 两次取数时间相差太远，差值可能只是期间行驶造成，不能下"谁对谁错"的结论。 */
    NOT_ALIGNED,

    /** 缺少一侧读数，只能声明口径，无法交叉校验。 */
    SINGLE_SOURCE,
}

/**
 * 首页车况（[VehicleStatus.odometerKm]）与服务端累计里程（[EnergyReport.totalMileageKm]）的比对结果。
 *
 * [deltaKm] 是 **App 车况减接口**：正数表示 App 多，负数表示 App 少。
 * [gapMs] 是两次取数的时间差；为 null 表示有一侧没有可信时间戳。
 */
data class MileageComparison(
    val vehicleKm: Double? = null,
    val vehicleAtMs: Long? = null,
    val serverKm: Double? = null,
    val serverAtMs: Long? = null,
    val deltaKm: Double? = null,
    val gapMs: Long? = null,
    val toleranceKm: Double = MileageConsistency.DEFAULT_TOLERANCE_KM,
    val status: MileageAlignment = MileageAlignment.SINGLE_SOURCE,
) {
    val absoluteDeltaKm: Double? get() = deltaKm?.let { abs(it) }
}

/**
 * 总里程一致性判据：**不替用户选一个数字，只把两个数字和它们的口径摆出来**。
 *
 * 车规底线不是"精确到小数点"，而是口径可声明、来源可追溯、两端不可静默分叉。
 * 因此这里只做三件事：
 * 1. 两侧都有值才做比对；
 * 2. 时间差超过 [VERDICT_WINDOW_MS] 就不下结论（差值可能只是期间行驶）；
 * 3. 时间对齐且差值超过 [DEFAULT_TOLERANCE_KM] 时判为 [MileageAlignment.DIVERGENT]，
 *    界面必须同时展示两个值，而不是只显示其中一个。
 */
object MileageConsistency {

    /** 车端总里程取整到 km，服务端同单位；2 km 容差覆盖取整与短时同步偏差。 */
    const val DEFAULT_TOLERANCE_KM = 2.0

    /** 超过 5 分钟就不再判定"一致/不一致"：两次读数不是同一时刻，差值无法归因。 */
    const val VERDICT_WINDOW_MS = 5 * 60_000L

    fun compare(
        vehicleKm: Double?,
        vehicleAtMs: Long?,
        serverKm: Double?,
        serverAtMs: Long?,
        toleranceKm: Double = DEFAULT_TOLERANCE_KM,
    ): MileageComparison {
        if (vehicleKm == null || serverKm == null) {
            return MileageComparison(
                vehicleKm = vehicleKm,
                vehicleAtMs = vehicleAtMs,
                serverKm = serverKm,
                serverAtMs = serverAtMs,
                toleranceKm = toleranceKm,
                status = MileageAlignment.SINGLE_SOURCE,
            )
        }
        val delta = vehicleKm - serverKm
        val gap = if (vehicleAtMs != null && serverAtMs != null && vehicleAtMs > 0 && serverAtMs > 0) {
            abs(vehicleAtMs - serverAtMs)
        } else {
            null
        }
        val status = when {
            gap == null || gap > VERDICT_WINDOW_MS -> MileageAlignment.NOT_ALIGNED
            abs(delta) > toleranceKm -> MileageAlignment.DIVERGENT
            else -> MileageAlignment.CONSISTENT
        }
        return MileageComparison(
            vehicleKm = vehicleKm,
            vehicleAtMs = vehicleAtMs,
            serverKm = serverKm,
            serverAtMs = serverAtMs,
            deltaKm = delta,
            gapMs = gap,
            toleranceKm = toleranceKm,
            status = status,
        )
    }
}

/** 比对结论的界面文案；纯函数，便于锁死"不一致时不能只说一致"。 */
object MileageConsistencyCopy {

    fun headline(comparison: MileageComparison): String = when (comparison.status) {
        MileageAlignment.CONSISTENT ->
            "与 App 车况一致（相差 ${kmText(comparison.absoluteDeltaKm)}，容差 ${kmText(comparison.toleranceKm)}）"

        MileageAlignment.DIVERGENT ->
            "与 App 车况不一致：相差 ${kmText(comparison.absoluteDeltaKm)}；两个来源数值均保留，请核对"

        MileageAlignment.NOT_ALIGNED -> {
            val reason = comparison.gapMs?.let { "两次取数相差 ${gapText(it)}" } ?: "两次取数缺少时间戳"
            "与 App 车况相差 ${kmText(comparison.absoluteDeltaKm)}；$reason，未做一致性判断"
        }

        MileageAlignment.SINGLE_SOURCE -> "只有单一来源，无法交叉校验"
    }

    /** 两个来源的原始读数；界面再补各自的时间戳。 */
    fun values(comparison: MileageComparison): String = listOfNotNull(
        comparison.vehicleKm?.let { "App 车况 ${kmText(it)}" },
        comparison.serverKm?.let { "接口 ${kmText(it)}" },
    ).joinToString(" · ")

    private fun kmText(value: Double?): String {
        if (value == null || !value.isFinite()) return "—"
        return if (value >= 100 || value == value.toLong().toDouble()) {
            String.format(Locale.US, "%.0f km", value)
        } else {
            String.format(Locale.US, "%.1f km", value)
        }
    }

    private fun gapText(gapMs: Long): String {
        val minutes = gapMs / 60_000L
        if (minutes < 1L) return "不到 1 分钟"
        if (minutes < 60L) return "$minutes 分钟"
        val hours = minutes / 60L
        val rest = minutes % 60L
        return if (rest == 0L) "$hours 小时" else "$hours 小时 $rest 分"
    }
}
