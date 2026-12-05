package com.milan.b01.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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

/** 用户可调参数：刷新节奏、数据保留、通知开关。 */
data class AppSettings(
    val pollSeconds: Int = DEFAULT_POLL_SECONDS,
    val backgroundEnabled: Boolean = true,
    val backgroundMinutes: Int = DEFAULT_BACKGROUND_MINUTES,
    val retentionDays: Int = DEFAULT_RETENTION_DAYS,
    /** 产品通知总开关；系统通知权限仍需单独授予。 */
    val alertsEnabled: Boolean = true,
    val chargeAlertsEnabled: Boolean = true,
    val securityAlertsEnabled: Boolean = true,
    val lowSocAlertsEnabled: Boolean = true,
    val lowSocThreshold: Int = DEFAULT_LOW_SOC_THRESHOLD,
) {
    companion object {
        const val DEFAULT_POLL_SECONDS = 30
        const val DEFAULT_BACKGROUND_MINUTES = 15
        const val DEFAULT_RETENTION_DAYS = 60
        const val DEFAULT_LOW_SOC_THRESHOLD = 20

        /** 首页轮询可选间隔（秒）。 */
        val POLL_OPTIONS = listOf(15, 30, 60, 120)

        /** 后台刷新可选间隔（分钟），WorkManager 周期任务最短 15 分钟。 */
        val BACKGROUND_OPTIONS = listOf(15, 30, 60)

        /** 本地历史保留天数。 */
        val RETENTION_OPTIONS = listOf(30, 60, 90)

        /** 低电量提醒阈值（百分比）。 */
        val LOW_SOC_OPTIONS = listOf(10, 15, 20, 25, 30)
    }
}

class SettingsRepository(private val context: Context) {

    val settings: Flow<AppSettings> = context.settingsStore.data.map { prefs ->
        AppSettings(
            pollSeconds = prefs[KEY_POLL] ?: AppSettings.DEFAULT_POLL_SECONDS,
            backgroundEnabled = prefs[KEY_BACKGROUND_ON] ?: true,
            backgroundMinutes = prefs[KEY_BACKGROUND_MINUTES] ?: AppSettings.DEFAULT_BACKGROUND_MINUTES,
            retentionDays = prefs[KEY_RETENTION] ?: AppSettings.DEFAULT_RETENTION_DAYS,
            alertsEnabled = prefs[KEY_ALERTS_ON] ?: true,
            chargeAlertsEnabled = prefs[KEY_CHARGE_ALERTS] ?: true,
            securityAlertsEnabled = prefs[KEY_SECURITY_ALERTS] ?: true,
            lowSocAlertsEnabled = prefs[KEY_LOW_SOC_ALERTS] ?: true,
            lowSocThreshold = prefs[KEY_LOW_SOC_THRESHOLD] ?: AppSettings.DEFAULT_LOW_SOC_THRESHOLD,
        )
    }.flowOn(Dispatchers.IO)

    /** 一次性读取当前设置（后台任务、轮询间隔等非 Composable 场景）。 */
    suspend fun snapshot(): AppSettings = settings.first()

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

    suspend fun setAlertsEnabled(enabled: Boolean) {
        context.settingsStore.edit { it[KEY_ALERTS_ON] = enabled }
    }

    suspend fun setChargeAlertsEnabled(enabled: Boolean) {
        context.settingsStore.edit { it[KEY_CHARGE_ALERTS] = enabled }
    }

    suspend fun setSecurityAlertsEnabled(enabled: Boolean) {
        context.settingsStore.edit { it[KEY_SECURITY_ALERTS] = enabled }
    }

    suspend fun setLowSocAlertsEnabled(enabled: Boolean) {
        context.settingsStore.edit { it[KEY_LOW_SOC_ALERTS] = enabled }
    }

    suspend fun setLowSocThreshold(percent: Int) {
        context.settingsStore.edit { it[KEY_LOW_SOC_THRESHOLD] = percent.coerceIn(5, 50) }
    }

    private companion object {
        val KEY_POLL = intPreferencesKey("poll_seconds")
        val KEY_BACKGROUND_ON = booleanPreferencesKey("background_enabled")
        val KEY_BACKGROUND_MINUTES = intPreferencesKey("background_minutes")
        val KEY_RETENTION = intPreferencesKey("retention_days")
        val KEY_ALERTS_ON = booleanPreferencesKey("alerts_enabled")
        val KEY_CHARGE_ALERTS = booleanPreferencesKey("alert_charge_enabled")
        val KEY_SECURITY_ALERTS = booleanPreferencesKey("alert_security_enabled")
        val KEY_LOW_SOC_ALERTS = booleanPreferencesKey("alert_low_soc_enabled")
        val KEY_LOW_SOC_THRESHOLD = intPreferencesKey("alert_low_soc_threshold")
    }
}
