package com.milan.b01.data

import android.content.Context

/**
 * 行程采样仓库。
 *
 * 只做两件事：把一次车况写成 [TripSampleEntity]；把窗口内的采样交给
 * [TripSampleBuilder] 重建。它不碰 UI，也不做地址解析，方便单测直接对着
 * 内存数据库跑。
 */
class TripSampleStore(context: Context) {

    private val dao = MilanDatabase.get(context).tripSamples()

    /**
     * 写入一条采样。
     *
     * 同一辆车 10 秒内只留一条：前台服务最短 30 秒一轮，10 秒去重只是为了防止
     * “手动刷新 + 服务轮询”在同一秒各写一条，把积分间隔变成 0。
     *
     * 返回 false 表示没有可记录的事实（连车速/里程/SOC/电压电流都没有），
     * 不写空行。
     */
    suspend fun record(status: VehicleStatus, atMs: Long = status.capturedAtMs): Boolean {
        val vin = status.vin.trim()
        if (vin.isEmpty() || atMs <= 0L) return false

        val voltage = number(status.signals, "batteryVoltage", "batteryVoltageV", "packVoltage")
        val current = number(status.signals, "batteryCurrent", "batteryCurrentA", "packCurrent")
        val hasFact = status.speedKmh != null ||
            status.odometerKm != null ||
            status.soc != null ||
            voltage != null ||
            current != null ||
            (status.latitude != null && status.longitude != null)
        if (!hasFact) return false

        val latest = dao.latest(vin)
        if (latest != null && atMs - latest.atMs in 0..9_999L) return false

        dao.insert(
            TripSampleEntity(
                vin = vin,
                atMs = atMs,
                speedKmh = status.speedKmh,
                soc = status.soc,
                rangeKm = status.rangeKm,
                odometerKm = status.odometerKm,
                packVoltageV = voltage,
                packCurrentA = current,
                latitude = status.latitude,
                longitude = status.longitude,
                charging = status.isCharging,
                gear = status.gear,
            ),
        )
        return true
    }

    /** 读取窗口内的采样并重建。`nowMs` 之前的最后一段若还没停够 10 分钟，不会出现。 */
    suspend fun load(vin: String, days: Int, nowMs: Long = System.currentTimeMillis()): List<CollectedTrip> {
        if (vin.isBlank() || days <= 0) return emptyList()
        val since = nowMs - days.coerceAtMost(90) * DAY_MS
        val samples = dao.since(vin.trim(), since)
        return TripSampleBuilder.build(
            samples.map { it.toPoint() },
            nowMs = nowMs,
        )
    }

    suspend fun clear() {
        dao.clear()
    }

    suspend fun prune(beforeMs: Long) {
        dao.deleteOlderThan(beforeMs)
    }
}

internal fun TripSampleEntity.toPoint(): TripSamplePoint = TripSamplePoint(
    atMs = atMs,
    speedKmh = speedKmh,
    soc = soc,
    rangeKm = rangeKm,
    odometerKm = odometerKm,
    packVoltageV = packVoltageV,
    packCurrentA = packCurrentA,
    latitude = latitude,
    longitude = longitude,
    charging = charging,
    gear = gear,
)

/** 依次尝试多个命名信号，返回第一个能解析的数字；全部缺失时 null。 */
internal fun number(signals: Map<String, String>, vararg keys: String): Double? {
    for (key in keys) {
        val raw = signals[key]?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: continue
        val value = raw.toDoubleOrNull() ?: continue
        if (value.isFinite()) return value
    }
    return null
}

private const val DAY_MS = 24 * 60 * 60 * 1000L
