package com.milan.b01.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.milan.b01.control.ControlPhaseFacts
import com.milan.b01.control.ControlPhaseState
import com.milan.b01.control.ControlPhaseTransition
import com.milan.b01.control.EffectDirective
import com.milan.b01.control.QueuedPhase
import com.milan.b01.control.RunningPhase
import com.milan.b01.control.UncertainPhase
import com.milan.b01.control.VerificationDirective

private val K = StatusMirrorKeys

/**
 * 纯内核 [com.milan.b01.control.ControlPhaseMachine] 与 SharedPreferences 之间的唯一适配层。
 *
 * 读：一次 `prefs.all` 把三组相位键 + effect + 待确认槽位读成 [ControlPhaseFacts]，
 * 保证同一次迁移看到的是同一时刻的值，也不再逐键触发 JNI。
 *
 * 写：只写“新旧状态不同”的键，仍然是一次 `edit {}`。键名、旧数据迁移与 TTL
 * 留在 data 层，迁移规则本身在 :core 里穷举测试。
 */
internal object ControlPhasePersistence {

    fun read(
        prefs: SharedPreferences,
        vin: String,
        pendingId: Long?,
    ): ControlPhaseFacts {
        val values = prefs.all
        val state = ControlPhaseState(
            queued = values.string(K.controlKey(K.KEY_QUEUED, vin))?.let {
                QueuedPhase(
                    label = it,
                    sinceMs = values.long(K.controlKey(K.KEY_QUEUED_AT, vin), 0L),
                    untilMs = values.long(K.controlKey(K.KEY_QUEUED_UNTIL, vin), 0L),
                )
            },
            running = values.string(K.controlKey(K.KEY_PENDING, vin))?.let {
                RunningPhase(it, values.long(K.controlKey(K.KEY_PENDING_AT, vin), 0L))
            },
            uncertain = values.string(K.controlKey(K.KEY_UNCERTAIN, vin))?.let {
                UncertainPhase(it, values.long(K.controlKey(K.KEY_UNCERTAIN_AT, vin), 0L))
            },
            message = values.string(K.controlKey(K.KEY_CONTROL_MESSAGE, vin)),
            failed = values.bool(K.controlKey(K.KEY_CONTROL_FAILED, vin)),
        )
        val verifyPhase = ControlVerificationStore.phaseOf(values, vin)
        return ControlPhaseFacts(
            state = state,
            vin = vin,
            pendingId = pendingId,
            activeId = ControlPhaseIdentity.activeId(values, vin),
            effectLabel = values.string(K.KEY_EFFECT),
            effectVin = values.string(K.KEY_EFFECT_VIN),
            effectId = values.long(K.KEY_EFFECT_ID, 0L),
            verifyLabel = values.string(K.controlKey(K.KEY_VERIFY_LABEL, vin)),
            verifyWaiting = verifyPhase == VerificationPhase.WAITING,
            verifyExtra = values.stringSet(K.controlKey(K.KEY_VERIFY_PENDING, vin)).orEmpty(),
        )
    }

    /** 状态与指令都没变时不必写盘，也不必让快照缓存失效。 */
    fun isNoOp(facts: ControlPhaseFacts, transition: ControlPhaseTransition): Boolean =
        transition == ControlPhaseTransition(facts.state)

    fun apply(
        prefs: SharedPreferences,
        facts: ControlPhaseFacts,
        transition: ControlPhaseTransition,
        after: SharedPreferences.Editor.() -> Unit = {},
    ) {
        prefs.edit {
            writeState(facts.vin, facts.state, transition.state)
            writeEffect(facts, transition.effect)
            writeVerification(facts, transition.verification)
            after()
        }
    }

    private fun SharedPreferences.Editor.writeState(
        vin: String,
        old: ControlPhaseState,
        new: ControlPhaseState,
    ) {
        if (old.queued != new.queued) {
            val queued = new.queued
            if (queued == null) {
                remove(K.controlKey(K.KEY_QUEUED, vin))
                remove(K.controlKey(K.KEY_QUEUED_AT, vin))
                remove(K.controlKey(K.KEY_QUEUED_UNTIL, vin))
            } else {
                putString(K.controlKey(K.KEY_QUEUED, vin), queued.label)
                putLong(K.controlKey(K.KEY_QUEUED_AT, vin), queued.sinceMs)
                putLong(K.controlKey(K.KEY_QUEUED_UNTIL, vin), queued.untilMs)
            }
        }
        if (old.running != new.running) {
            val running = new.running
            if (running == null) {
                remove(K.controlKey(K.KEY_PENDING, vin))
                remove(K.controlKey(K.KEY_PENDING_AT, vin))
            } else {
                putString(K.controlKey(K.KEY_PENDING, vin), running.label)
                putLong(K.controlKey(K.KEY_PENDING_AT, vin), running.sinceMs)
            }
        }
        if (old.uncertain != new.uncertain) {
            val uncertain = new.uncertain
            if (uncertain == null) {
                remove(K.controlKey(K.KEY_UNCERTAIN, vin))
                remove(K.controlKey(K.KEY_UNCERTAIN_AT, vin))
            } else {
                putString(K.controlKey(K.KEY_UNCERTAIN, vin), uncertain.label)
                putLong(K.controlKey(K.KEY_UNCERTAIN_AT, vin), uncertain.sinceMs)
            }
        }
        if (old.message != new.message) {
            val message = new.message
            if (message == null) {
                remove(K.controlKey(K.KEY_CONTROL_MESSAGE, vin))
            } else {
                putString(K.controlKey(K.KEY_CONTROL_MESSAGE, vin), message)
            }
        }
        if (old.failed != new.failed) {
            // 有文案时写显式 false；没有文案时删键，和旧实现的键形状一致。
            if (new.message == null) {
                remove(K.controlKey(K.KEY_CONTROL_FAILED, vin))
            } else {
                putBoolean(K.controlKey(K.KEY_CONTROL_FAILED, vin), new.failed)
            }
        }
    }

    private fun SharedPreferences.Editor.writeEffect(
        facts: ControlPhaseFacts,
        directive: EffectDirective,
    ) {
        when (directive) {
            EffectDirective.Keep -> Unit
            EffectDirective.Clear -> {
                remove(K.KEY_EFFECT)
                remove(K.KEY_EFFECT_AT)
                remove(K.KEY_EFFECT_VIN)
                remove(K.KEY_EFFECT_ID)
            }
            is EffectDirective.Set -> {
                putString(K.KEY_EFFECT, directive.label)
                putLong(K.KEY_EFFECT_AT, directive.atMs)
                putString(K.KEY_EFFECT_VIN, facts.vin)
                facts.pendingId?.takeIf { it > 0L }?.let { putLong(K.KEY_EFFECT_ID, it) }
            }
            is EffectDirective.Renew -> {
                facts.effectLabel?.let { putString(K.KEY_EFFECT, it) }
                putLong(K.KEY_EFFECT_AT, directive.atMs)
                putString(K.KEY_EFFECT_VIN, facts.vin)
                facts.pendingId?.takeIf { it > 0L }?.let { putLong(K.KEY_EFFECT_ID, it) }
            }
        }
    }

    private fun SharedPreferences.Editor.writeVerification(
        facts: ControlPhaseFacts,
        directive: VerificationDirective,
    ) {
        when (directive) {
            VerificationDirective.Keep -> Unit
            VerificationDirective.Clear -> ControlVerificationStore.clearFor(this, facts.vin)
            is VerificationDirective.SetWaiting -> {
                putString(K.controlKey(K.KEY_VERIFY_LABEL, facts.vin), directive.label)
                putString(K.controlKey(K.KEY_VERIFY_PHASE, facts.vin), VerificationPhase.WAITING.name)
                putString(K.controlKey(K.KEY_VERIFY_REASON, facts.vin), directive.reason)
                putLong(K.controlKey(K.KEY_VERIFY_SINCE, facts.vin), directive.sinceMs)
            }
            is VerificationDirective.AddExtra -> {
                putStringSet(
                    K.controlKey(K.KEY_VERIFY_PENDING, facts.vin),
                    facts.verifyExtra + directive.label,
                )
            }
        }
    }

    private fun Map<String, *>.string(key: String): String? = this[key] as? String

    private fun Map<String, *>.long(key: String, fallback: Long): Long =
        (this[key] as? Long) ?: fallback

    private fun Map<String, *>.bool(key: String): Boolean = (this[key] as? Boolean) ?: false

    private fun Map<String, *>.stringSet(key: String): Set<String>? =
        (this[key] as? Set<*>)?.mapNotNull { it as? String }?.toSet()
}
