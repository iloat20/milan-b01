package com.milan.b01.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "milan_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** 用户可调参数：车辆参数、刷新节奏、数据保留。 */
data class AppSettings(
    val electricityPrice: Double = DEFAULT_PRICE,
    val batteryKwh: Double = DEFAULT_BATTERY,
    val pollSeconds: Int = DEFAULT_POLL_SECONDS,
    val backgroundEnabled: Boolean = true,
    val backgroundMinutes: Int = DEFAULT_BACKGROUND_MINUTES,
    val retentionDays: Int = DEFAULT_RETENTION_DAYS,
) {
    companion object {
        const val DEFAULT_PRICE = 0.6
        /**
         * 默认电池容量 67 kWh。
         *
         * 当前数据页不再用容量 × SOC 增量折算电量或电耗，这个值只作为车辆参数保存，
         * 不参与任何展示统计；保留字段是为了兼容已有设置与后续诊断。
         */
        const val DEFAULT_BATTERY = 67.0
        const val DEFAULT_POLL_SECONDS = 30
        const val DEFAULT_BACKGROUND_MINUTES = 15
        const val DEFAULT_RETENTION_DAYS = 60

        /** 首页轮询可选间隔（秒）。 */
        val POLL_OPTIONS = listOf(15, 30, 60, 120)

        /** 后台刷新可选间隔（分钟），WorkManager 周期任务最短 15 分钟。 */
        val BACKGROUND_OPTIONS = listOf(15, 30, 60)

        /** 本地历史保留天数。 */
        val RETENTION_OPTIONS = listOf(30, 60, 90)
    }
}

class SettingsRepository(private val context: Context) {

    val settings: Flow<AppSettings> = context.settingsStore.data.map { prefs ->
        AppSettings(
            electricityPrice = prefs[KEY_PRICE] ?: AppSettings.DEFAULT_PRICE,
            batteryKwh = prefs[KEY_BATTERY] ?: AppSettings.DEFAULT_BATTERY,
            pollSeconds = prefs[KEY_POLL] ?: AppSettings.DEFAULT_POLL_SECONDS,
            backgroundEnabled = prefs[KEY_BACKGROUND_ON] ?: true,
            backgroundMinutes = prefs[KEY_BACKGROUND_MINUTES] ?: AppSettings.DEFAULT_BACKGROUND_MINUTES,
            retentionDays = prefs[KEY_RETENTION] ?: AppSettings.DEFAULT_RETENTION_DAYS,
        )
    }.flowOn(Dispatchers.IO)

    /** 一次性读取当前设置（后台任务、轮询间隔等非 Composable 场景）。 */
    suspend fun snapshot(): AppSettings = settings.first()

    suspend fun setElectricityPrice(value: Double) {
        context.settingsStore.edit { it[KEY_PRICE] = value.coerceIn(0.0, 10.0) }
    }

    suspend fun setBatteryKwh(value: Double) {
        context.settingsStore.edit { it[KEY_BATTERY] = value.coerceIn(10.0, 200.0) }
    }

    suspend fun setPollSeconds(seconds: Int) {
        context.settingsStore.edit { it[KEY_POLL] = seconds.coerceIn(5, 600) }
    }

    suspend fun setBackgroundEnabled(enabled: Boolean) {
        context.settingsStore.edit { it[KEY_BACKGROUND_ON] = enabled }
    }

    suspend fun setBackgroundMinutes(minutes: Int) {
        context.settingsStore.edit { it[KEY_BACKGROUND_MINUTES] = minutes.coerceIn(15, 60) }
    }

    suspend fun setRetentionDays(days: Int) {
        context.settingsStore.edit { it[KEY_RETENTION] = days.coerceIn(7, 365) }
    }

    private companion object {
        val KEY_PRICE = doublePreferencesKey("electricity_price")
        val KEY_BATTERY = doublePreferencesKey("battery_kwh")
        val KEY_POLL = intPreferencesKey("poll_seconds")
        val KEY_BACKGROUND_ON = booleanPreferencesKey("background_enabled")
        val KEY_BACKGROUND_MINUTES = intPreferencesKey("background_minutes")
        val KEY_RETENTION = intPreferencesKey("retention_days")
    }
}
