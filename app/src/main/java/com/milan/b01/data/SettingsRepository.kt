package com.milan.b01.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore("milan_settings")

/** 用户可调参数：电价、电池容量、生物识别开关。 */
data class AppSettings(
    val electricityPrice: Double = DEFAULT_PRICE,
    val batteryKwh: Double = DEFAULT_BATTERY,
) {
    companion object {
        const val DEFAULT_PRICE = 0.6
        const val DEFAULT_BATTERY = 50.0
    }
}

class SettingsRepository(private val context: Context) {

    val settings: Flow<AppSettings> = context.settingsStore.data.map { prefs ->
        AppSettings(
            electricityPrice = prefs[KEY_PRICE] ?: AppSettings.DEFAULT_PRICE,
            batteryKwh = prefs[KEY_BATTERY] ?: AppSettings.DEFAULT_BATTERY,
        )
    }

    suspend fun setElectricityPrice(value: Double) {
        context.settingsStore.edit { it[KEY_PRICE] = value.coerceIn(0.0, 10.0) }
    }

    suspend fun setBatteryKwh(value: Double) {
        context.settingsStore.edit { it[KEY_BATTERY] = value.coerceIn(10.0, 200.0) }
    }

    private companion object {
        val KEY_PRICE = doublePreferencesKey("electricity_price")
        val KEY_BATTERY = doublePreferencesKey("battery_kwh")
    }
}
