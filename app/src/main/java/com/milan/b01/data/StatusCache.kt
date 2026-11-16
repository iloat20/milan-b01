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
            prefs[KEY_UPDATED] = status.capturedAtMs
            prefs.remove(KEY_ERROR)
        }
    }

    suspend fun writeError(message: String) {
        context.statusStore.edit { prefs ->
            prefs[KEY_ERROR] = message
            prefs[KEY_UPDATED] = System.currentTimeMillis()
        }
    }

    private companion object {
        val KEY_VIN = stringPreferencesKey("vin")
        val KEY_NAME = stringPreferencesKey("name")
        val KEY_SOC = intPreferencesKey("soc")
        val KEY_RANGE = intPreferencesKey("range")
        val KEY_CHARGING = booleanPreferencesKey("charging")
        val KEY_LOCKED = booleanPreferencesKey("locked")
        val KEY_UPDATED = longPreferencesKey("updated_at")
        val KEY_ERROR = stringPreferencesKey("error")
    }
}
