package com.milan.b01.data

import android.content.Context
import androidx.core.content.edit

/**
 * 控车相位：已排队 / 执行中 / 结果确认中 / 结果文案 / 乐观 effect。
 *
 * 只碰"展示相位"，不碰快照里的车况字段；后者由 [StatusSnapshotStore] 负责。
 * 每写一次相位都让快照缓存失效，下一次 [StatusSnapshotStore.peek] 才会读到新相位。
 */
internal object ControlPhaseStore {

    /**
     * 收到指令、已落库并入队，但 Worker 还没开始执行。
     *
     * 与 [begin] 分开的理由：系统入口的 onClick 返回之后 WorkManager 才会调度 Worker，
     * 中间可能隔几百毫秒也可能隔几分钟（Doze）。这段只能叫"已排队"。
     */
    fun queue(context: Context, label: String, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return queue(context, label, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        val verifyLabel = prefs.getString(
            StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin),
            null,
        )
        val verifyWaiting = ControlVerificationStore.isWaiting(prefs, vin)
        prefs.edit {
            putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin), label)
            putLong(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin),
                System.currentTimeMillis(),
            )
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            // 新指令开始：上一条的乐观控制字段不能继续冒充本车当前状态。
            remove(StatusMirrorKeys.KEY_EFFECT)
            remove(StatusMirrorKeys.KEY_EFFECT_AT)
            remove(StatusMirrorKeys.KEY_EFFECT_VIN)
            // 新指令开始：只清同一条的“待确认”；另一条仍 WAITING 的记录必须留着。
            if (verifyLabel == null || verifyLabel == label || !verifyWaiting) {
                ControlVerificationStore.clearFor(this, vin)
            }
        }
        StatusSnapshotStore.invalidate()
    }

    /** Worker 真正开始执行：把"已排队"升级成"执行中"，两个键不能同时存在。 */
    fun begin(context: Context, label: String, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return begin(context, label, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        val verifyLabel = prefs.getString(
            StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin),
            null,
        )
        val verifyWaiting = ControlVerificationStore.isWaiting(prefs, vin)
        prefs.edit {
            putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING, vin), label)
            putLong(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING_AT, vin),
                System.currentTimeMillis(),
            )
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            remove(StatusMirrorKeys.KEY_EFFECT)
            remove(StatusMirrorKeys.KEY_EFFECT_AT)
            remove(StatusMirrorKeys.KEY_EFFECT_VIN)
            if (verifyLabel == null || verifyLabel == label || !verifyWaiting) {
                ControlVerificationStore.clearFor(this, vin)
            }
        }
        StatusSnapshotStore.invalidate()
    }

    /** 控车结束：清掉执行中与排队标记；[message] 为 null 表示成功（不保留提示）。 */
    fun finish(context: Context, message: String?, failed: Boolean, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return finish(context, message, failed, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        prefs.edit {
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin))
            if (message.isNullOrBlank()) {
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
            } else {
                putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin), message)
                putBoolean(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin), failed)
            }
        }
        StatusSnapshotStore.invalidate()
    }

    /** 用户主动收起提示：连镜像一起清，避免小组件/磁贴继续显示旧失败文案。 */
    fun clearMessage(context: Context, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return clearMessage(context, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        prefs.edit {
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
        }
        StatusSnapshotStore.invalidate()
    }

    /**
     * 指令结果未知：把"执行中/已排队"换成"结果确认中"，并清掉上一次的结果文案。
     *
     * 这条路径没有拿到本次执行证据，必须清掉上一条指令留下的乐观状态，
     * 否则旧 effect 会在 20 秒内继续冒充本次结果。
     */
    fun markUncertain(context: Context, label: String, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return markUncertain(context, label, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        val verifyLabel = prefs.getString(
            StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin),
            null,
        )
        val verifyWaiting = ControlVerificationStore.isWaiting(prefs, vin)
        prefs.edit {
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
            remove(StatusMirrorKeys.KEY_EFFECT)
            remove(StatusMirrorKeys.KEY_EFFECT_AT)
            remove(StatusMirrorKeys.KEY_EFFECT_VIN)
            // 只清本条/已结案的记录；另一条仍 WAITING 的记录不能被“结果确认中”顶掉。
            if (verifyLabel == null || verifyLabel == label || !verifyWaiting) {
                ControlVerificationStore.clearFor(this, vin)
            }
            putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN, vin), label)
            putLong(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN_AT, vin),
                System.currentTimeMillis(),
            )
        }
        StatusSnapshotStore.invalidate()
    }

    /** 裁决结束（成功、失败或放弃）：撤掉"结果确认中"。 */
    fun resolveUncertain(context: Context, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return resolveUncertain(context, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        prefs.edit {
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN_AT, vin))
        }
        StatusSnapshotStore.invalidate()
    }

    /**
     * 已发出、未确认执行：撤掉"执行中/已排队/结果确认中"，写入待确认记录。
     *
     * **不写 effect**：没有执行证据，就不能把状态翻成"已上锁/已开空调"。
     * 这与 [noteSuccess] 的边界就是"有没有拿到确认"。
     */
    fun markSentUnconfirmed(context: Context, label: String, reason: UnconfirmedReason, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return markSentUnconfirmed(context, label, reason, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        val currentLabel = prefs.getString(
            StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin),
            null,
        )
        val currentPhase = ControlVerificationStore.phaseOf(prefs, vin)
        val pendingKey = StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PENDING, vin)
        // 已有另一条 WAITING 时不能覆盖：单槽位写死会让第一条永远等不到裁决，
        // 第二条又从界面消失。把后来的 label 收进附加集合，队列里的行仍各自裁决。
        if (currentLabel != null && currentLabel != label && currentPhase == VerificationPhase.WAITING) {
            val pending = prefs.getStringSet(pendingKey, emptySet()).orEmpty().toMutableSet()
            pending += label
            prefs.edit {
                // 这条指令自己的执行中/已排队标记要撤掉，否则会盖在另一条 WAITING 上，
                // 让首页一直显示“执行中”直到 2 分钟 TTL。
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING_AT, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN_AT, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
                remove(StatusMirrorKeys.KEY_EFFECT)
                remove(StatusMirrorKeys.KEY_EFFECT_AT)
                remove(StatusMirrorKeys.KEY_EFFECT_VIN)
                putStringSet(pendingKey, pending)
            }
            StatusSnapshotStore.invalidate()
            return
        }
        prefs.edit {
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
            remove(StatusMirrorKeys.KEY_EFFECT)
            remove(StatusMirrorKeys.KEY_EFFECT_AT)
            remove(StatusMirrorKeys.KEY_EFFECT_VIN)
            putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin), label)
            putString(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_PHASE, vin),
                VerificationPhase.WAITING.name,
            )
            putString(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_REASON, vin),
                reason.name,
            )
            putLong(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_SINCE, vin),
                System.currentTimeMillis(),
            )
        }
        StatusSnapshotStore.invalidate()
    }

    /** 控车结束后记录乐观状态；遥测滞后期内小组件/磁贴按指令语义显示。 */
    fun noteSuccess(context: Context, label: String, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return noteSuccess(context, label, targetVin)
        val now = System.currentTimeMillis()
        val prefs = StatusMirrorKeys.prefs(context)
        prefs.edit {
            putString(StatusMirrorKeys.KEY_EFFECT, label)
            putLong(StatusMirrorKeys.KEY_EFFECT_AT, now)
            putString(StatusMirrorKeys.KEY_EFFECT_VIN, vin)
            putLong(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_LAST_CONTROL_AT, vin), now)
        }
        // 先让本地缓存失效，下面 peek 才会读到刚写的 effect，而不是旧快照。
        StatusSnapshotStore.invalidate()
        // 只把"控车相关的字段"（锁止/空调/后备箱/车窗等）落进快照：
        // 不重新拉整份车况，SOC/续航/位置保持原值；20 秒 effect 过期后，
        // 小组件/磁贴仍能看到这次指令翻转后的控制状态，而不是闪回旧值。
        // 这里只写控制键，不能整份 write：后台刷新可能刚好写了更新的 SOC/续航，
        // 用旧快照覆盖会把那些字段退回去。
        // 用户可能在指令返回前已切到另一台车：只有快照仍是本车时才写控制字段，
        // 否则会把 A 车的锁止/空调写进 B 车的镜像。
        StatusSnapshotStore.peek(context)?.let { snapshot ->
            if (vin.isNotBlank() && snapshot.vin.isNotBlank() && snapshot.vin != vin) return@let
            prefs.edit {
                val locked = snapshot.locked
                if (locked == null) {
                    remove(StatusMirrorKeys.KEY_LOCKED)
                } else {
                    putInt(StatusMirrorKeys.KEY_LOCKED, if (locked) 1 else 0)
                }
                val ac = snapshot.acOn
                if (ac == null) {
                    remove(StatusMirrorKeys.KEY_AC_ON)
                } else {
                    putInt(StatusMirrorKeys.KEY_AC_ON, if (ac) 1 else 0)
                }
                val trunk = snapshot.trunkOpen
                if (trunk == null) {
                    remove(StatusMirrorKeys.KEY_TRUNK)
                } else {
                    putInt(StatusMirrorKeys.KEY_TRUNK, if (trunk) 1 else 0)
                }
                val window = snapshot.windowOpen
                if (window == null) {
                    remove(StatusMirrorKeys.KEY_WINDOW)
                } else {
                    putInt(StatusMirrorKeys.KEY_WINDOW, if (window) 1 else 0)
                }
                val sentry = snapshot.sentryOn
                if (sentry == null) {
                    remove(StatusMirrorKeys.KEY_SENTRY)
                } else {
                    putInt(StatusMirrorKeys.KEY_SENTRY, if (sentry) 1 else 0)
                }
            }
        }
        StatusSnapshotStore.invalidate()
    }

    /** 仍在有效期内的乐观状态指令名；传 [vin] 时只接受同一台车的 effect。 */
    fun activeEffect(context: Context, vin: String?): String? {
        val prefs = StatusMirrorKeys.prefs(context)
        val effectVin = prefs.getString(StatusMirrorKeys.KEY_EFFECT_VIN, null).orEmpty()
        if (vin != null && effectVin.isNotBlank() && effectVin != vin) return null
        return prefs.getString(StatusMirrorKeys.KEY_EFFECT, null)
            ?.takeIf {
                System.currentTimeMillis() - prefs.getLong(StatusMirrorKeys.KEY_EFFECT_AT, 0L) <=
                    StatusMirrorKeys.EFFECT_TTL_MS
            }
    }
}
