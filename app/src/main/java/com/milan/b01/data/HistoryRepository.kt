package com.milan.b01.data

import android.content.Context
import kotlin.math.abs

/**
 * 本地车况历史：为充电曲线、里程统计提供数据。
 *
 * 采样由前台轮询与后台刷新共同写入，写入前按充电状态做疏密控制，避免无意义膨胀。
 */
class HistoryRepository(private val context: Context) {

    private val dao = MilanDatabase.get(context).samples()

    /** 记录一次车况快照（自动去重、自动清理过期数据）。 */
    suspend fun record(status: VehicleStatus) {
        val soc = status.soc ?: return
        val last = dao.latest(status.vin)
        if (last != null) {
            val changed = last.charging != status.isCharging || abs(last.soc - soc) >= 1.0
            val interval = status.capturedAtMs - last.atMs
            val minInterval = if (status.isCharging) CHARGING_INTERVAL_MS else IDLE_INTERVAL_MS
            if (!changed && interval < minInterval) return
            if (changed && interval < MIN_INTERVAL_MS) return
        }
        dao.insert(
            StatusSample(
                vin = status.vin,
                atMs = status.capturedAtMs,
                soc = soc,
                charging = status.isCharging,
                rangeKm = status.rangeKm,
                odometerKm = status.odometerKm,
            ),
        )
        val retentionDays = runCatching { SettingsRepository(context).snapshot().retentionDays }
            .getOrDefault(AppSettings.DEFAULT_RETENTION_DAYS)
        dao.deleteOlderThan(status.capturedAtMs - retentionDays * DAY_MS)
    }

    /** 最近 [days] 天的充电会话，按开始时间倒序。 */
    suspend fun chargeSessions(vin: String, days: Int, batteryKwh: Double): List<ChargeSession> {
        val since = System.currentTimeMillis() - days * DAY_MS
        val samples = dao.since(vin, since)
        return ChargeSessionBuilder.build(samples, batteryKwh).map { it.copy(vin = vin) }
    }

    /** 采样覆盖区间内的里程增量（拿不到足够样本时返回 null）。 */
    suspend fun mileageDelta(vin: String, days: Int): Double? {
        val since = System.currentTimeMillis() - days * DAY_MS
        val samples = dao.since(vin, since).mapNotNull { it.odometerKm }
        if (samples.size < 2) return null
        val delta = samples.last() - samples.first()
        return if (delta >= 0) delta else null
    }

    /** 采样覆盖区间内的电耗（kWh/100km），样本不足返回 null。 */
    suspend fun efficiency(vin: String, days: Int, batteryKwh: Double): Double? {
        val mileage = mileageDelta(vin, days) ?: return null
        if (mileage < 1.0) return null
        val sessions = chargeSessions(vin, days, batteryKwh)
        val energy = sessions.sumOf { it.energyKwh }
        if (energy <= 0.0) return null
        return energy / mileage * 100.0
    }

    /** 每日行驶里程（按当天里程表最大-最小估算）。 */
    suspend fun mileageTrend(vin: String, days: Int): List<EnergyPoint> {
        val since = System.currentTimeMillis() - days * DAY_MS
        val samples = dao.since(vin, since)
        if (samples.size < 2) return emptyList()
        val byDay = samples.groupBy { sample ->
            java.time.Instant.ofEpochMilli(sample.atMs)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
        }
        return byDay.toSortedMap().mapNotNull { (day, list) ->
            val odometers = list.mapNotNull { it.odometerKm }
            if (odometers.size < 2) return@mapNotNull null
            val km = odometers.max() - odometers.min()
            EnergyPoint(
                label = String.format(java.util.Locale.US, "%d/%d", day.monthValue, day.dayOfMonth),
                value = if (km >= 0) km else 0.0,
            )
        }.takeLast(days)
    }

    /** 导出用：最近 [days] 天的原始采样。 */
    suspend fun exportSamples(vin: String, days: Int): List<StatusSample> {
        val since = System.currentTimeMillis() - days * DAY_MS
        return dao.since(vin, since)
    }

    /**
     * 最近 [days] 天的电量曲线（时间正序）。点数过多时按步长抽样，保留首尾。
     */
    suspend fun socSeries(vin: String, days: Int, maxPoints: Int = 60): List<EnergyPoint> {
        val since = System.currentTimeMillis() - days * DAY_MS
        val samples = dao.since(vin, since)
        if (samples.size < 2) return emptyList()
        val step = (samples.size / maxPoints.coerceAtLeast(2)).coerceAtLeast(1)
        val formatter = java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.getDefault())
        return samples
            .filterIndexed { index, _ -> index % step == 0 || index == samples.lastIndex }
            .map { EnergyPoint(formatter.format(java.util.Date(it.atMs)), it.soc) }
    }

    suspend fun clear() {
        dao.clear()
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val CHARGING_INTERVAL_MS = 5 * 60_000L
        const val IDLE_INTERVAL_MS = 30 * 60_000L
        const val MIN_INTERVAL_MS = 60_000L
    }
}
