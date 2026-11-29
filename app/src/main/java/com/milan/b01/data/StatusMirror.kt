package com.milan.b01.data

import android.content.Context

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

    fun write(context: Context, snapshot: StatusSnapshot) =
        StatusSnapshotStore.write(context, snapshot)

    fun writeError(
        context: Context,
        message: String,
        atMs: Long,
        expectedVin: String? = null,
    ) = StatusSnapshotStore.writeError(context, message, atMs, expectedVin)

    fun queueControl(context: Context, label: String, vin: String = "", ttlMs: Long = StatusMirrorKeys.PENDING_TTL_MS) =
        ControlPhaseStore.queue(context, label, vin, ttlMs)

    fun beginControl(context: Context, label: String, vin: String = "") =
        ControlPhaseStore.begin(context, label, vin)

    /** 点击即翻：只改展示层 effect，不改控车完成时间与原始遥测。 */
    fun previewControl(context: Context, label: String, vin: String = "") =
        ControlPhaseStore.preview(context, label, vin)

    fun finishControl(context: Context, message: String?, failed: Boolean = false, vin: String = "") =
        ControlPhaseStore.finish(context, message, failed, vin)

    fun clearControlMessage(context: Context, vin: String = "") =
        ControlPhaseStore.clearMessage(context, vin)

    fun markUncertain(context: Context, label: String, vin: String = "") =
        ControlPhaseStore.markUncertain(context, label, vin)

    fun resolveUncertain(context: Context, vin: String = "") =
        ControlPhaseStore.resolveUncertain(context, vin)

    fun markSentUnconfirmed(context: Context, label: String, reason: UnconfirmedReason, vin: String = "") =
        ControlPhaseStore.markSentUnconfirmed(context, label, reason, vin)

    fun markVerificationResult(
        context: Context,
        label: String,
        phase: VerificationPhase,
        vin: String = "",
    ) = ControlVerificationStore.markResult(context, label, phase, vin)

    fun clearVerification(context: Context, label: String? = null, vin: String = "") =
        ControlVerificationStore.clear(context, label, vin)

    fun noteSuccess(context: Context, label: String, vin: String = "") =
        ControlPhaseStore.noteSuccess(context, label, vin)

    fun activeEffect(context: Context, vin: String? = null): String? =
        ControlPhaseStore.activeEffect(context, vin)

    fun peek(context: Context): StatusSnapshot? = StatusSnapshotStore.peek(context)

    /**
     * 原始遥测快照：只给控车因果证据用（preState），不含展示层 effect。
     * UI/磁贴仍用 [peek]。
     */
    fun peekObserved(context: Context): StatusSnapshot? = StatusSnapshotStore.peekObserved(context)
}
