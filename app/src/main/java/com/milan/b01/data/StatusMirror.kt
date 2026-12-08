package com.milan.b01.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit

/**
 * 磁贴与小组件读取用的同步镜像门面。
 *
 * 保留这个 `object` 的原因是**公开 API 兼容**：首页、磁贴、小组件、Worker 和单测都按
 * `StatusMirror.xxx(context, ...)` 调用，签名与键名一个都没变。内部实现已按职责拆开：
 *
 * - [StatusSnapshotStore]：车况快照与 1 秒内存缓存；
 * - [ControlPhaseStore]：已排队 / 执行中 / 结果确认中 / 结果文案 / 乐观 effect；
 * - [ControlVerificationStore]："已发出、待确认"的单槽位 + 附加集合；
 * - [LegacyControlKeyMigrator]：旧版无 VIN key 的一次性迁移；
 * - [StatusMirrorKeys]：键名、TTL 与 VIN 槽位规则。
 *
 * 这里只做转发，不承载任何业务判断——要改行为，改对应的 store，不要往门面里加 if。
 */
object StatusMirror {

    const val PREFS = StatusMirrorKeys.PREFS

    fun warm(context: Context) = StatusSnapshotStore.warm(context)

    fun clear(context: Context) = StatusSnapshotStore.clear(context)

    fun write(context: Context, snapshot: StatusSnapshot): Boolean =
        StatusSnapshotStore.write(context, snapshot)

    fun writeError(
        context: Context,
        message: String,
        atMs: Long,
        expectedVin: String? = null,
    ) = StatusSnapshotStore.writeError(context, message, atMs, expectedVin)

    fun queueControl(
        context: Context,
        label: String,
        vin: String = "",
        ttlMs: Long = StatusMirrorKeys.PENDING_TTL_MS,
        pendingId: Long? = null,
    ) = ControlPhaseStore.queue(context, label, vin, ttlMs, pendingId)

    fun beginControl(
        context: Context,
        label: String,
        vin: String = "",
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) = ControlPhaseStore.begin(context, label, vin, pendingId, issuedAtMs)

    /** 终态一次收口：在一次镜像写入里落相位 + effect（W2）。 */
    fun settleControl(
        context: Context,
        message: String?,
        failed: Boolean,
        effectLabel: String?,
        vin: String = "",
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) = ControlPhaseStore.settle(context, message, failed, effectLabel, vin, pendingId, issuedAtMs)

    /** 点击即翻：只改展示层 effect，不改控车完成时间与原始遥测。 */
    fun previewControl(context: Context, label: String, vin: String = "", pendingId: Long? = null) =
        ControlPhaseStore.preview(context, label, vin, pendingId)

    fun finishControl(
        context: Context,
        message: String?,
        failed: Boolean = false,
        vin: String = "",
        pendingId: Long? = null,
    ) = ControlPhaseStore.finish(context, message, failed, vin, pendingId)

    fun clearControlMessage(context: Context, vin: String = "") =
        ControlPhaseStore.clearMessage(context, vin)

    fun markUncertain(context: Context, label: String, vin: String = "", pendingId: Long? = null) =
        ControlPhaseStore.markUncertain(context, label, vin, pendingId)

    fun resolveUncertain(context: Context, vin: String = "") =
        ControlPhaseStore.resolveUncertain(context, vin)

    fun markSentUnconfirmed(
        context: Context,
        label: String,
        reason: UnconfirmedReason,
        vin: String = "",
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) = ControlPhaseStore.markSentUnconfirmed(context, label, reason, vin, pendingId, issuedAtMs)

    fun markVerificationResult(
        context: Context,
        label: String,
        phase: VerificationPhase,
        vin: String = "",
    ) = ControlVerificationStore.markResult(context, label, phase, vin)

    fun clearVerification(context: Context, label: String? = null, vin: String = "") =
        ControlVerificationStore.clear(context, label, vin)

    fun noteSuccess(
        context: Context,
        label: String,
        vin: String = "",
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) = ControlPhaseStore.noteSuccess(context, label, vin, pendingId, issuedAtMs)

    /**
     * 清掉没有队列活动行支撑的孤儿相位。
     *
     * 只清 transient（已排队/执行中/结果确认中/WAITING 待确认/过期 effect），
     * 不碰已经结案的“未生效/无法确认”卡片：那是用户需要看到的结果。
     */
    fun clearTransient(context: Context, vin: String = "", reason: String = "") {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return clearTransient(context, targetVin, reason)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        // 只记 reason，不记 VIN：release 没有剥离 Log.d（proguard-rules.pro 里没有
        // assumenosideeffects），VIN 会随 logcat 一起被上报/导出。排查时按 reason 定位即可，
        // 真要看是那台车，用 debug 包。
        Log.d("Milan", "clear transient control phase reason=$reason")
        prefs.edit {
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_PENDING_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_AT, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN, vin))
            remove(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_UNCERTAIN_AT, vin))
            ControlPhaseIdentity.clearActive(this, vin)
            if (ControlPhaseIdentity.effectMatches(prefs, vin, null)) {
                remove(StatusMirrorKeys.KEY_EFFECT)
                remove(StatusMirrorKeys.KEY_EFFECT_AT)
                remove(StatusMirrorKeys.KEY_EFFECT_VIN)
                ControlPhaseIdentity.clearEffectId(this)
            }
            if (ControlVerificationStore.isWaiting(prefs, vin)) {
                ControlVerificationStore.clearFor(this, vin)
            }
        }
        ControlStateStore.commit(context, "phase:clear-transient")
    }

    fun activeEffect(context: Context, vin: String? = null): String? =
        ControlPhaseStore.activeEffect(context, vin)

    /** [activeEffect] 的写入时刻；无 effect、已过期或不属于 [vin] 时返回 0。 */
    fun activeEffectAt(context: Context, vin: String? = null): Long =
        ControlPhaseStore.activeEffectAt(context, vin)

    /** 当前 effect 绑定的队列行 id；0 表示老数据/未绑定。 */
    fun activeEffectBoundId(context: Context, vin: String? = null): Long =
        ControlPhaseStore.activeEffectBoundId(context, vin)

    fun peek(context: Context): StatusSnapshot? = StatusSnapshotStore.peek(context)

    /**
     * 原始遥测快照：只给控车因果证据用（preState），不含展示层 effect。
     * UI/磁贴仍用 [peek]。
     */
    fun peekObserved(context: Context): StatusSnapshot? = StatusSnapshotStore.peekObserved(context)
}
