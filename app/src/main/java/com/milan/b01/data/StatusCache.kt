package com.milan.b01.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.statusStore: DataStore<Preferences> by preferencesDataStore("milan_status_cache")

/** 小组件与后台任务共享的最近一次车况快照。 */
data class StatusSnapshot(
    val vin: String = "",
    val name: String = "我的 B01",
    val soc: Int? = null,
    val rangeKm: Int? = null,
    val charging: Boolean = false,
    val locked: Boolean? = null,
    val acOn: Boolean? = null,
    val updatedAtMs: Long = 0L,
    val error: String? = null,
)

/** 车况缓存：WorkManager 刷新后写入，桌面小组件读取。 */
class StatusCache(private val context: Context) {

    val snapshot: Flow<StatusSnapshot> = context.statusStore.data.map { prefs ->
        StatusSnapshot(
            vin = prefs[KEY_VIN].orEmpty(),
            name = prefs[KEY_NAME].orEmpty().ifEmpty { "我的 B01" },
            soc = prefs[KEY_SOC]?.takeIf { it >= 0 },
            rangeKm = prefs[KEY_RANGE]?.takeIf { it >= 0 },
            charging = prefs[KEY_CHARGING] ?: false,
            locked = prefs[KEY_LOCKED],
            acOn = prefs[KEY_AC],
            updatedAtMs = prefs[KEY_UPDATED] ?: 0L,
            error = prefs[KEY_ERROR],
        )
    }

    suspend fun write(status: VehicleStatus, name: String) {
        context.statusStore.edit { prefs ->
            prefs[KEY_VIN] = status.vin
            prefs[KEY_NAME] = name
            prefs[KEY_SOC] = status.soc?.toInt() ?: -1
            prefs[KEY_RANGE] = status.rangeKm?.toInt() ?: -1
            prefs[KEY_CHARGING] = status.isCharging
            status.locked?.let { prefs[KEY_LOCKED] = it }
            status.signals["acSwitch"]?.let { prefs[KEY_AC] = it == "1" }
            prefs[KEY_UPDATED] = status.capturedAtMs
            prefs.remove(KEY_ERROR)
        }
        StatusMirror.write(
            context,
            StatusSnapshot(
                vin = status.vin,
                name = name,
                soc = status.soc?.toInt(),
                rangeKm = status.rangeKm?.toInt(),
                charging = status.isCharging,
                locked = status.locked,
                acOn = status.signals["acSwitch"]?.let { it == "1" },
                updatedAtMs = status.capturedAtMs,
            ),
        )
    }

    /** 清空本地快照（设置里的"清空本地缓存"）。 */
    suspend fun clear() {
        context.statusStore.edit { it.clear() }
        context.getSharedPreferences("milan_tile_prefs", Context.MODE_PRIVATE).edit().clear().apply()
    }

    suspend fun writeError(message: String) {
        val now = System.currentTimeMillis()
        context.statusStore.edit { prefs ->
            prefs[KEY_ERROR] = message
            prefs[KEY_UPDATED] = now
        }
        StatusMirror.writeError(context, message, now)
    }

    private companion object {
        val KEY_VIN = stringPreferencesKey("vin")
        val KEY_NAME = stringPreferencesKey("name")
        val KEY_SOC = intPreferencesKey("soc")
        val KEY_RANGE = intPreferencesKey("range")
        val KEY_CHARGING = booleanPreferencesKey("charging")
        val KEY_LOCKED = booleanPreferencesKey("locked")
        val KEY_AC = booleanPreferencesKey("ac_on")
        val KEY_UPDATED = longPreferencesKey("updated_at")
        val KEY_ERROR = stringPreferencesKey("error")
    }
}

/**
 * 磁贴读取用的同步镜像。
 *
 * Quick Settings 的 TileService 只能同步取数，DataStore 是异步的，
 * 因此写缓存时顺手写一份 SharedPreferences。
 */
object StatusMirror {

    private const val PREFS = "milan_tile_prefs"

    fun write(context: Context, snapshot: StatusSnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_NAME, snapshot.name)
            .putInt(KEY_SOC, snapshot.soc ?: -1)
            .putInt(KEY_RANGE, snapshot.rangeKm ?: -1)
            .putBoolean(KEY_CHARGING, snapshot.charging)
            .putBoolean(KEY_AC, snapshot.acOn ?: false)
            .putBoolean(KEY_LOCKED, snapshot.locked == true)
            .putLong(KEY_UPDATED, snapshot.updatedAtMs)
            .remove(KEY_ERROR)
            .apply()
    }

    fun writeError(context: Context, message: String, atMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ERROR, message)
            .putLong(KEY_UPDATED, atMs)
            .apply()
    }

    fun peek(context: Context): StatusSnapshot? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_UPDATED)) return null
        return StatusSnapshot(
            name = prefs.getString(KEY_NAME, null).orEmpty().ifEmpty { "我的 B01" },
            soc = prefs.getInt(KEY_SOC, -1).takeIf { it >= 0 },
            rangeKm = prefs.getInt(KEY_RANGE, -1).takeIf { it >= 0 },
            charging = prefs.getBoolean(KEY_CHARGING, false),
            acOn = if (prefs.contains(KEY_AC)) prefs.getBoolean(KEY_AC, false) else null,
            locked = if (prefs.contains(KEY_LOCKED)) prefs.getBoolean(KEY_LOCKED, false) else null,
            updatedAtMs = prefs.getLong(KEY_UPDATED, 0L),
            error = prefs.getString(KEY_ERROR, null),
        )
    }

    private const val KEY_NAME = "name"
    private const val KEY_SOC = "soc"
    private const val KEY_RANGE = "range"
    private const val KEY_CHARGING = "charging"
    private const val KEY_LOCKED = "locked"
    private const val KEY_AC = "ac_on"
    private const val KEY_UPDATED = "updated_at"
    private const val KEY_ERROR = "error"
}
