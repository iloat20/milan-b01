package com.milan.b01.data

import android.content.Context
import android.content.SharedPreferences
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
    fun queue(context: Context, label: String, vin: String, ttlMs: Long = StatusMirrorKeys.PENDING_TTL_MS) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return queue(context, label, targetVin, ttlMs)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        val verifyLabel = prefs.getString(
            StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_VERIFY_LABEL, vin),
            null,
        )
        val verifyWaiting = ControlVerificationStore.isWaiting(prefs, vin)
        val now = System.currentTimeMillis()
        prefs.edit {
            putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin), label)
            putLong(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin),
                now,
            )
            // 展示窗口与队列行共用同一个 TTL：敏感动作 2 分钟、上锁/关窗 30 分钟。
            // 以前 UI 固定 2 分钟后消失，但 DB 里的 PENDING 还在，用户再点会被
            // activeCount 挡住却看不到“已排队”，像按钮坏了。
            putLong(
                StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, vin),
                now + ttlMs.coerceAtLeast(0L),
            )
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            // 新指令开始：上一条的乐观控制字段不能继续冒充本车当前状态。
            // 本次指令的"点击即翻"由调用方在落库成功后调 [preview] 写入。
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

    /**
     * 点击瞬间的乐观预览：只写展示层 effect，把状态翻到指令的目标一侧
     * （解锁→未上锁、开后备箱→后备箱未关）。
     *
     * 与 [noteSuccess] 的差别只有一个字段：不写 `LAST_CONTROL_AT`——那是"控车完成时间"，
     * 还没拿到结果就改掉它，等于在桌面上伪造一次完成。原始遥测不受影响（[peekObserved]）。
     * 失败/未确认收口时由 [finish]、[markUncertain]、[markSentUnconfirmed] 清掉这份 effect。
     */
    fun preview(context: Context, label: String, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return preview(context, label, targetVin)
        // 没有可展示目标态的指令（鸣笛、解锁充电枪）不写 effect：翻了也没字段可变。
        if (!StatusSnapshotStore.hasDisplayEffect(label)) return
        val prefs = StatusMirrorKeys.prefs(context)
        prefs.edit {
            putString(StatusMirrorKeys.KEY_EFFECT, label)
            putLong(StatusMirrorKeys.KEY_EFFECT_AT, System.currentTimeMillis())
            putString(StatusMirrorKeys.KEY_EFFECT_VIN, targetVin)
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
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            remove(StatusMirrorKeys.KEY_EFFECT)
            remove(StatusMirrorKeys.KEY_EFFECT_AT)
            remove(StatusMirrorKeys.KEY_EFFECT_VIN)
            // 执行中就把展示值翻到指令的目标一侧：解锁→未上锁、开后备箱→后备箱未关。
            // 这是"我们已经决定并开始执行"，不是"车已经回报"——所以只写 effect（展示层），
            // 原始遥测与 preState 用的 peekObserved 完全不受影响。
            // 成功时 [noteSuccess] 会刷新这份 effect，失败/不确定时由 [finish]/[markUncertain] 清掉。
            if (StatusSnapshotStore.hasDisplayEffect(label)) {
                putString(StatusMirrorKeys.KEY_EFFECT, label)
                putLong(StatusMirrorKeys.KEY_EFFECT_AT, System.currentTimeMillis())
                putString(StatusMirrorKeys.KEY_EFFECT_VIN, targetVin)
            }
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
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, vin))
            if (message.isNullOrBlank()) {
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
            } else {
                putString(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin), message)
                putBoolean(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin), failed)
            }
            // 失败要把"执行中那一刻翻过去的状态"退回来：否则桌面会继续显示"未上锁"，
            // 而车其实还锁着，直到 20 秒 effect 过期。成功（message 为空）保留 noteSuccess 写的 effect。
            // 只撤属于本车的那一份：换车后旧车迟到的失败，不能把新车刚翻过去的状态抹掉。
            if (failed && effectIsFor(prefs, vin)) {
                remove(StatusMirrorKeys.KEY_EFFECT)
                remove(StatusMirrorKeys.KEY_EFFECT_AT)
                remove(StatusMirrorKeys.KEY_EFFECT_VIN)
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
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
            if (effectIsFor(prefs, vin)) {
                remove(StatusMirrorKeys.KEY_EFFECT)
                remove(StatusMirrorKeys.KEY_EFFECT_AT)
                remove(StatusMirrorKeys.KEY_EFFECT_VIN)
            }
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
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN_AT, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
                remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
                if (effectIsFor(prefs, vin)) {
                    remove(StatusMirrorKeys.KEY_EFFECT)
                    remove(StatusMirrorKeys.KEY_EFFECT_AT)
                    remove(StatusMirrorKeys.KEY_EFFECT_VIN)
                }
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
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_MESSAGE, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_CONTROL_FAILED, vin))
            if (effectIsFor(prefs, vin)) {
                remove(StatusMirrorKeys.KEY_EFFECT)
                remove(StatusMirrorKeys.KEY_EFFECT_AT)
                remove(StatusMirrorKeys.KEY_EFFECT_VIN)
            }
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
        // effect 只属于展示层。**不把 effect 应用后的控制字段写回基础快照**：
        // 否则 20 秒后 effect 过期，乐观推断仍留在原始遥测里，下一次控车的
        // preState 会把“上一次指令的推断”当成“这次指令前的真实状态”。
        // 需要持续展示新状态时，等下一次真实车况刷新；这里宁可短暂回旧值，也不污染证据。
        StatusSnapshotStore.invalidate()
    }

    /** 仍在有效期内的乐观状态指令名；传 [vin] 时只接受同一台车的 effect。 */
    fun activeEffect(context: Context, vin: String?): String? {
        val prefs = StatusMirrorKeys.prefs(context)
        val effectVin = prefs.getString(StatusMirrorKeys.KEY_EFFECT_VIN, null).orEmpty()
        if (vin != null && effectVin.isNotBlank() && effectVin != vin) return null
        return prefs.getString(StatusMirrorKeys.KEY_EFFECT, null)
            ?.takeIf {
                StatusTtl.isFresh(
                    System.currentTimeMillis(),
                    prefs.getLong(StatusMirrorKeys.KEY_EFFECT_AT, 0L),
                    StatusMirrorKeys.EFFECT_TTL_MS,
                )
            }
    }

    /**
     * 当前 effect 是否属于 [vin]。
     *
     * effect 是单槽位（同一时刻只展示最近一次控车的翻面），key 不带 VIN；
     * 收尾时若不加这一道判断，A 车迟到的失败/未确认会把 B 车刚翻过去的状态一起抹掉。
     * effectVin 为空是历史数据，按“可能属于本车”处理，保持旧行为。
     */
    private fun effectIsFor(prefs: SharedPreferences, vin: String): Boolean {
        val effectVin = prefs.getString(StatusMirrorKeys.KEY_EFFECT_VIN, null).orEmpty()
        return effectVin.isBlank() || effectVin == vin
    }
}
