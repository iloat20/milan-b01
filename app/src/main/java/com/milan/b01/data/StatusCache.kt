package com.milan.b01.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 车况缓存：WorkManager 刷新后写入，桌面小组件与磁贴读取。
 *
 * 之前这里同时写 DataStore 和 SharedPreferences 两份同样的快照：DataStore 那份**没有任何读取方**
 * （小组件/磁贴都只能同步取数，走 [StatusMirror.peek]），却在前台每 60 秒推一次，
 * 等于每天 1400+ 次没人读的文件写。现在只留一份（SharedPreferences 镜像），
 * 顺带消除了"两份快照可能不一致"的隐患。
 */
class StatusCache(private val context: Context) {

    suspend fun write(status: VehicleStatus, name: String) = withContext(Dispatchers.IO) {
        StatusMirror.write(
            context,
            StatusSnapshot(
                vin = status.vin,
                name = name.ifBlank { "我的 B01" },
                soc = status.soc?.toInt(),
                rangeKm = status.rangeKm?.toInt(),
                charging = status.isCharging,
                chargeState = status.chargeState,
                trunkOpen = StatusMapper.trunkOpen(status.signals),
                locked = status.locked,
                // 三态：走 StatusMapper.acOn（会 trim、认 "true"），未上报时保持 null。
                // 以前这里写 `signals["acSwitch"]?.let { it == "1" }`，没上报就被写成 false。
                acOn = StatusMapper.acOn(status.signals),
                windowOpen = status.windowOpen,
                sentryOn = status.sentryOn,
                updatedAtMs = status.capturedAtMs,
                odometerKm = status.odometerKm,
                insideTempC = status.insideTempC,
                gear = status.gear,
                tyrePressures = status.tyrePressures,
                chargeRemainMinutes = status.chargeRemainMinutes,
                speedKmh = status.speedKmh,
                latitude = status.latitude,
                longitude = status.longitude,
            ),
        )
    }

    /** 清空本地快照（设置里的"清空本地缓存"）。 */
    suspend fun clear() = withContext(Dispatchers.IO) {
        StatusMirror.clear(context)
    }

    suspend fun writeError(message: String) = withContext(Dispatchers.IO) {
        StatusMirror.writeError(context, message, System.currentTimeMillis())
    }
}
