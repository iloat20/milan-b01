package com.milan.b01.data

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * 旧版控制 key → 当前 VIN 槽位的一次性迁移。
 *
 * 旧版本没有"这条控制文案属于哪台车"的记录，只能以升级那一刻的 VIN 为准：
 * 它正是旧界面当时显示的车。迁移只做一次（旧 key 删掉后不再命中），
 * 不会在 A/B 车间反复复制。
 *
 * 锁只保护迁移自身：它必须在任何写/读之前拿到同一把锁，
 * 但不要与快照缓存锁嵌套，否则 warm 与 peek 会形成锁序反转。
 */
internal object LegacyControlKeyMigrator {

    private val lock = Any()

    fun migrate(prefs: SharedPreferences) {
        synchronized(lock) {
            val vin = prefs.getString(StatusMirrorKeys.KEY_VIN, null)?.trim().orEmpty()
            if (vin.isBlank()) return
            val hasLegacy = StatusMirrorKeys.LEGACY_CONTROL_KEYS.any { prefs.contains(it) }
            if (!hasLegacy) return
            prefs.edit {
                copyString(prefs, StatusMirrorKeys.KEY_PENDING, vin)
                copyLong(prefs, StatusMirrorKeys.KEY_PENDING_AT, vin)
                copyString(prefs, StatusMirrorKeys.KEY_QUEUED, vin)
                copyLong(prefs, StatusMirrorKeys.KEY_QUEUED_AT, vin)
                copyString(prefs, StatusMirrorKeys.KEY_UNCERTAIN, vin)
                copyLong(prefs, StatusMirrorKeys.KEY_UNCERTAIN_AT, vin)
                copyLong(prefs, StatusMirrorKeys.KEY_LAST_CONTROL_AT, vin)
                copyString(prefs, StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin)
                copyBoolean(prefs, StatusMirrorKeys.KEY_CONTROL_FAILED, vin)
                copyString(prefs, StatusMirrorKeys.KEY_VERIFY_LABEL, vin)
                copyString(prefs, StatusMirrorKeys.KEY_VERIFY_PHASE, vin)
                copyString(prefs, StatusMirrorKeys.KEY_VERIFY_REASON, vin)
                copyLong(prefs, StatusMirrorKeys.KEY_VERIFY_SINCE, vin)
                copyStringSet(prefs, StatusMirrorKeys.KEY_VERIFY_PENDING, vin)
                StatusMirrorKeys.LEGACY_CONTROL_KEYS.forEach { remove(it) }
            }
        }
    }

    private fun SharedPreferences.Editor.copyString(
        prefs: SharedPreferences,
        base: String,
        vin: String,
    ) {
        val target = StatusMirrorKeys.controlKey(base, vin)
        if (!prefs.contains(target)) prefs.getString(base, null)?.let { putString(target, it) }
    }

    private fun SharedPreferences.Editor.copyLong(
        prefs: SharedPreferences,
        base: String,
        vin: String,
    ) {
        val target = StatusMirrorKeys.controlKey(base, vin)
        if (!prefs.contains(target) && prefs.contains(base)) {
            putLong(target, prefs.getLong(base, 0L))
        }
    }

    private fun SharedPreferences.Editor.copyBoolean(
        prefs: SharedPreferences,
        base: String,
        vin: String,
    ) {
        val target = StatusMirrorKeys.controlKey(base, vin)
        if (!prefs.contains(target) && prefs.contains(base)) {
            putBoolean(target, prefs.getBoolean(base, false))
        }
    }

    private fun SharedPreferences.Editor.copyStringSet(
        prefs: SharedPreferences,
        base: String,
        vin: String,
    ) {
        val target = StatusMirrorKeys.controlKey(base, vin)
        if (!prefs.contains(target) && prefs.contains(base)) {
            @Suppress("UNCHECKED_CAST")
            (prefs.all[base] as? Set<String>)?.let { putStringSet(target, it) }
        }
    }
}
