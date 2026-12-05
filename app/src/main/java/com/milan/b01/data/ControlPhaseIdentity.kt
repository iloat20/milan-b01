package com.milan.b01.data

import android.content.SharedPreferences

/**
 * 展示相位与队列行 id 的绑定。
 *
 * 之前 `control_pending` / `control_queued` / `control_uncertain` 只按 label 和 VIN 分槽，
 * 连续两次“解锁”完全无法区分：第一条的迟到收尾会把第二条刚写的“执行中”清掉。
 * 这里把 [StatusMirrorKeys.KEY_ACTIVE_ID] 作为轻量关联键，所有清除操作先问一句
 * “我要清的那条，还是当前正在展示的那条吗”。
 *
 * 兼容策略：
 * - 老数据没有 id（读出来 0）→ 允许清，保持升级前的行为；
 * - 调用方没传 id（测试/旧入口）→ 允许清，等价于旧路径；
 * - 新路径写入 id 后，只有同 id 的收尾能清。
 */
internal object ControlPhaseIdentity {

    fun activeId(prefs: SharedPreferences, vin: String): Long =
        prefs.getLong(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_ACTIVE_ID, vin), 0L)

    /** 从一次 `SharedPreferences.all` 快照读取，避免小组件整帧重画时再触发单键 JNI。 */
    internal fun activeId(values: Map<String, *>, vin: String): Long =
        (values[StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_ACTIVE_ID, vin)] as? Long) ?: 0L

    fun canClear(prefs: SharedPreferences, vin: String, pendingId: Long?): Boolean {
        if (pendingId == null || pendingId <= 0L) return true
        val active = activeId(prefs, vin)
        return active == 0L || active == pendingId
    }

    /**
     * 新相位写入：允许覆盖更老的 id，拒绝被更老的迟到写入盖住。
     *
     * 队列行 id 单调递增，因此 id 大小就是“谁更新”的可靠顺序。
     */
    fun canWrite(prefs: SharedPreferences, vin: String, pendingId: Long?): Boolean {
        if (pendingId == null || pendingId <= 0L) return true
        val active = activeId(prefs, vin)
        return active == 0L || pendingId >= active
    }

    fun markActive(editor: SharedPreferences.Editor, vin: String, pendingId: Long?) {
        if (pendingId != null && pendingId > 0L) {
            editor.putLong(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_ACTIVE_ID, vin), pendingId)
        }
    }

    fun clearActive(editor: SharedPreferences.Editor, vin: String) {
        editor.remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_ACTIVE_ID, vin))
    }

    fun effectMatches(prefs: SharedPreferences, vin: String, pendingId: Long?): Boolean {
        val effectVin = prefs.getString(StatusMirrorKeys.KEY_EFFECT_VIN, null).orEmpty()
        if (effectVin.isNotBlank() && effectVin != vin) return false
        if (pendingId == null || pendingId <= 0L) return true
        val effectId = prefs.getLong(StatusMirrorKeys.KEY_EFFECT_ID, 0L)
        return effectId == 0L || effectId == pendingId
    }

    fun markEffect(editor: SharedPreferences.Editor, pendingId: Long?) {
        if (pendingId != null && pendingId > 0L) {
            editor.putLong(StatusMirrorKeys.KEY_EFFECT_ID, pendingId)
        }
    }

    fun clearEffectId(editor: SharedPreferences.Editor) {
        editor.remove(StatusMirrorKeys.KEY_EFFECT_ID)
    }
}
