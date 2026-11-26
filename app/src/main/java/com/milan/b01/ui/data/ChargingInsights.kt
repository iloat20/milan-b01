package com.milan.b01.ui.data

import com.milan.b01.data.DrivingRecordRange
import com.milan.b01.data.ServerChargeKind
import com.milan.b01.data.ServerChargeSession
import java.time.Instant
import java.time.ZoneId

/**
 * 服务端充电记录的派生摘要。
 *
 * 只用记录里真实存在的四个维度：起止时间、枪端电量、交/直流类型、开始时刻。
 * 不推电池容量、不按 SOC 折算电量、不用电价猜费用；所有均值都是“总量 ÷ 次数/总时长”，
 * 不把单次记录当样本做外推。
 */
internal data class ChargingTimeBucket(
    val label: String,
    val count: Int,
)

internal data class ChargingHabitSummary(
    val count: Int,
    val totalEnergyKwh: Double,
    val averageEnergyKwh: Double,
    val averageDurationMs: Long,
    /** 加权平均功率 = 总电量 ÷ 总充电时长；时长或电量为 0 时为 null。 */
    val averagePowerKw: Double?,
    val acCount: Int,
    val acEnergyKwh: Double,
    val dcCount: Int,
    val dcEnergyKwh: Double,
    val unknownCount: Int,
    /** 有充电记录的自然日数（同一天多次只算一天）。 */
    val chargingDays: Int,
    val largestSession: ServerChargeSession,
    /** 只列出有记录的时段，按 0–6、6–12、12–18、18–24 顺序。 */
    val timeBuckets: List<ChargingTimeBucket>,
)

internal fun chargingHabitSummary(
    sessions: List<ServerChargeSession>,
    zone: ZoneId = DrivingRecordRange.siteZone,
): ChargingHabitSummary? {
    if (sessions.isEmpty()) return null
    val totalEnergy = sessions.sumOf { it.energyKwh }
    val totalDuration = sessions.sumOf { it.durationMs }
    val averageCount = sessions.size
    val ac = sessions.filter { it.kind == ServerChargeKind.AC }
    val dc = sessions.filter { it.kind == ServerChargeKind.DC }
    val unknown = sessions.filter { it.kind == ServerChargeKind.UNKNOWN }
    val totalHours = totalDuration / 3_600_000.0
    return ChargingHabitSummary(
        count = averageCount,
        totalEnergyKwh = totalEnergy,
        averageEnergyKwh = totalEnergy / averageCount,
        averageDurationMs = totalDuration / averageCount,
        averagePowerKw = if (totalHours >= 1.0 / 60.0 && totalEnergy > 0.0) {
            (totalEnergy / totalHours).takeIf { it.isFinite() && it <= 500.0 }
        } else {
            null
        },
        acCount = ac.size,
        acEnergyKwh = ac.sumOf { it.energyKwh },
        dcCount = dc.size,
        dcEnergyKwh = dc.sumOf { it.energyKwh },
        unknownCount = unknown.size,
        chargingDays = sessions
            .map { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() }
            .distinct()
            .size,
        largestSession = sessions.maxBy { it.energyKwh },
        timeBuckets = chargingTimeBuckets(sessions, zone),
    )
}

/** 开始时刻分四段；跨零点的充电按“开始”归类，避免一次充电被拆成两段。 */
internal fun chargingTimeBuckets(
    sessions: List<ServerChargeSession>,
    zone: ZoneId = DrivingRecordRange.siteZone,
): List<ChargingTimeBucket> {
    val labels = listOf("夜间", "上午", "下午", "晚间")
    val counts = IntArray(labels.size)
    sessions.forEach { session ->
        val hour = Instant.ofEpochMilli(session.startMs).atZone(zone).hour
        val index = (hour / 6).coerceIn(0, labels.lastIndex)
        counts[index]++
    }
    // 四个时段固定输出，0 次也保留：用户能看出“没有晚间充电”，而不是以为被折叠隐藏。
    return labels.mapIndexed { index, label -> ChargingTimeBucket(label, counts[index]) }
}
