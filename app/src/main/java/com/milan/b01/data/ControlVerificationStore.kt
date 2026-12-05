package com.milan.b01.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * "已发出、待确认"的读写。
 *
 * 这一组状态只回答一个问题：**这条指令发出去了，车端有没有执行**。
 * 它不持有乐观 effect，也不写执行中/已排队——那些属于 [ControlPhaseStore]。
 *
 * 单槽位 + 附加集合的结构：界面只展示一条主记录（[StatusMirrorKeys.KEY_VERIFY_LABEL]），
 * 其余仍在 WAITING 的 label 收在 [StatusMirrorKeys.KEY_VERIFY_PENDING] 里，
 * 依次顶上来；否则第二条会把第一条顶丢，第一条永远等不到裁决。
 */
internal object ControlVerificationStore {

    /** 读取当前展示的待确认记录；WAITING 与终态用不同 TTL，避免按钮永久置灰。 */
    fun read(prefs: SharedPreferences, now: Long, vin: String): VerificationState? {
        val label = prefs.getString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin), null)
            ?: return null
        val phase = phaseOf(prefs, vin) ?: return null
        val sinceMs = prefs.getLong(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_SINCE, vin), 0L)
        val ttlMs = if (phase == VerificationPhase.WAITING) {
            StatusMirrorKeys.VERIFICATION_TTL_MS
        } else {
            StatusMirrorKeys.VERIFICATION_FINAL_TTL_MS
        }
        if (!StatusTtl.isFresh(now, sinceMs, ttlMs)) return null
        val reason = prefs.getString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_REASON, vin), null)
            ?.let { runCatching { UnconfirmedReason.valueOf(it) }.getOrNull() }
        return VerificationState(label, phase, reason, sinceMs)
    }

    /**
     * 与 [read] 相同，但只从一次 `SharedPreferences.all` 快照里取键。
     *
     * 小组件/磁贴一次重画会同步读整份车况，不能在这里再逐个键触发 JNI；
     * 调用方把同一份 `all` 传进来，既减少读取次数，也保证整帧看到的是同一时刻的值。
     */
    internal fun read(values: Map<String, *>, now: Long, vin: String): VerificationState? {
        val label = values[StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin)] as? String
            ?: return null
        val phase = phaseOf(values, vin) ?: return null
        val sinceMs = (values[StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_SINCE, vin)] as? Long) ?: 0L
        val ttlMs = if (phase == VerificationPhase.WAITING) {
            StatusMirrorKeys.VERIFICATION_TTL_MS
        } else {
            StatusMirrorKeys.VERIFICATION_FINAL_TTL_MS
        }
        if (!StatusTtl.isFresh(now, sinceMs, ttlMs)) return null
        val reason = (values[StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_REASON, vin)] as? String)
            ?.let { runCatching { UnconfirmedReason.valueOf(it) }.getOrNull() }
        return VerificationState(label, phase, reason, sinceMs)
    }

    fun phaseOf(prefs: SharedPreferences, vin: String): VerificationPhase? =
        prefs.getString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PHASE, vin), null)
            ?.let { runCatching { VerificationPhase.valueOf(it) }.getOrNull() }

    internal fun phaseOf(values: Map<String, *>, vin: String): VerificationPhase? =
        (values[StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PHASE, vin)] as? String)
            ?.let { runCatching { VerificationPhase.valueOf(it) }.getOrNull() }

    fun isWaiting(prefs: SharedPreferences, vin: String): Boolean =
        phaseOf(prefs, vin) == VerificationPhase.WAITING

    /** 裁决出终态：只更新**同一条** label，迟到的裁决不能覆盖刚发出的下一条。 */
    fun markResult(context: Context, label: String, phase: VerificationPhase, vin: String) {
        if (phase == VerificationPhase.WAITING) return
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return markResult(context, label, phase, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        val key = StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin)
        if (prefs.getString(key, null) != label) {
            // 不是当前展示的那条：它可能保存在附加集合里，结案后从集合移除。
            val pending = prefs.getStringSet(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PENDING, vin),
                emptySet(),
            ).orEmpty().toMutableSet()
            if (label in pending) {
                pending -= label
                prefs.edit {
                    putStringSet(
                        StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PENDING, vin),
                        pending,
                    )
                }
                ControlStateStore.commit(context, "verify:pending-result")
            }
            return
        }
        prefs.edit {
            putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PHASE, vin), phase.name)
            putLong(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_SINCE, vin),
                System.currentTimeMillis(),
            )
        }
        ControlStateStore.commit(context, "verify:result")
    }

    /**
     * 用户看过了终态，或这条指令已由遥测证明执行：撤掉待确认记录。
     *
     * @param label 非空时只清匹配 label；null 表示新一轮操作/用户主动收起，整条清掉。
     */
    fun clear(context: Context, label: String?, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return clear(context, label, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        val pendingKey = StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PENDING, vin)
        if (label == null) {
            prefs.edit { clearFor(this, vin) }
            ControlStateStore.commit(context, "verify:clear")
            return
        }
        val currentLabel = prefs.getString(
            StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin),
            null,
        )
        if (currentLabel != label) {
            // 清的是附加集合里的一条：只移除它，不动当前展示的那条。
            val pending = prefs.getStringSet(pendingKey, emptySet()).orEmpty().toMutableSet()
            if (label in pending) {
                pending -= label
                prefs.edit { putStringSet(pendingKey, pending) }
                ControlStateStore.commit(context, "verify:clear-pending")
            }
            return
        }
        val pending = prefs.getStringSet(pendingKey, emptySet()).orEmpty().toMutableSet()
        val next = pending.firstOrNull()
        prefs.edit {
            if (next == null) {
                clearFor(this, vin)
            } else {
                // 当前这条结案后把附加集合里的下一条顶上来，否则界面会误以为全部结案。
                pending -= next
                putStringSet(pendingKey, pending)
                putString(
                    StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin),
                    next,
                )
                putString(
                    StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PHASE, vin),
                    VerificationPhase.WAITING.name,
                )
                putString(
                    StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_REASON, vin),
                    UnconfirmedReason.NO_CONFIRMATION.name,
                )
                putLong(
                    StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_SINCE, vin),
                    System.currentTimeMillis(),
                )
            }
        }
        ControlStateStore.commit(context, "verify:clear")
    }

    /** 新指令开始时清掉上一条的待确认记录（包括已结案的卡片）。 */
    fun clearFor(editor: SharedPreferences.Editor, vin: String) {
        editor.remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin))
        editor.remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PHASE, vin))
        editor.remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_REASON, vin))
        editor.remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_SINCE, vin))
        editor.remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PENDING, vin))
    }
}
