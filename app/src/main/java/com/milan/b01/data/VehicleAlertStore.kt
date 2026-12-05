package com.milan.b01.data

import android.content.Context
import androidx.core.content.edit

/**
 * 通知边沿状态的持久化。
 *
 * 只存“上一次看到什么”，不存通知正文；同一 VIN 一份，切车不会把 A 车的充电状态
 * 当成 B 车的起点。SharedPreferences 足够：一次读 3 个键，写入只在车况刷新后发生。
 */
internal class VehicleAlertStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(vin: String): AlertMemory {
        if (vin.isBlank()) return AlertMemory()
        val charge = prefs.getInt(key("charge", vin), NO_STATE)
        return AlertMemory(
            lastChargeState = charge.takeIf { it != NO_STATE },
            lastSecurityFingerprint = prefs.getString(key("security", vin), null),
            lowSocNotified = prefs.getBoolean(key("low_soc", vin), false),
        )
    }

    fun write(vin: String, memory: AlertMemory) {
        if (vin.isBlank()) return
        prefs.edit {
            memory.lastChargeState?.let { putInt(key("charge", vin), it) }
                ?: remove(key("charge", vin))
            memory.lastSecurityFingerprint?.let { putString(key("security", vin), it) }
                ?: remove(key("security", vin))
            putBoolean(key("low_soc", vin), memory.lowSocNotified)
        }
    }

    fun clear() {
        prefs.edit { clear() }
    }

    private fun key(prefix: String, vin: String) = "${prefix}_$vin"

    private companion object {
        const val PREFS_NAME = "milan_vehicle_alerts"
        const val NO_STATE = -1
    }
}
