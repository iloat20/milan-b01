package com.milan.b01.app.di

import android.content.Context
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import com.milan.b01.domain.ControlMirror

/**
 * [ControlMirror] 的生产实现：把调用原样委托给已验证的 [StatusMirror]。
 *
 * 放在 `app.di` 而不是 `data`：`data` 不允许 import `domain`，而这里恰好是唯一
 * "两者都允许知道"的位置。薄壳不引入新逻辑，回滚只需换回静态调用。
 */
class StatusMirrorControlMirror(private val context: Context) : ControlMirror {

    override fun peek(): StatusSnapshot? = StatusMirror.peek(context)

    override fun peekObserved(): StatusSnapshot? = StatusMirror.peekObserved(context)

    override fun activeEffect(vin: String?): String? = StatusMirror.activeEffect(context, vin)

    override fun activeEffectAt(vin: String?): Long = StatusMirror.activeEffectAt(context, vin)

    override fun activeEffectBoundId(vin: String?): Long = StatusMirror.activeEffectBoundId(context, vin)

    override fun queue(label: String, vin: String, ttlMs: Long, pendingId: Long?) =
        StatusMirror.queueControl(context, label, vin, ttlMs, pendingId)

    override fun begin(label: String, vin: String, pendingId: Long?, issuedAtMs: Long) =
        StatusMirror.beginControl(context, label, vin, pendingId, issuedAtMs)

    override fun preview(label: String, vin: String, pendingId: Long?) =
        StatusMirror.previewControl(context, label, vin, pendingId)

    override fun finish(message: String?, vin: String, failed: Boolean, pendingId: Long?) =
        StatusMirror.finishControl(context, message, failed, vin, pendingId)

    override fun settle(
        message: String?,
        failed: Boolean,
        effectLabel: String?,
        vin: String,
        pendingId: Long?,
        issuedAtMs: Long,
    ) = StatusMirror.settleControl(context, message, failed, effectLabel, vin, pendingId, issuedAtMs)

    override fun noteSuccess(label: String, vin: String, pendingId: Long?) =
        StatusMirror.noteSuccess(context, label, vin, pendingId)

    override fun markUncertain(label: String, vin: String, pendingId: Long?) =
        StatusMirror.markUncertain(context, label, vin, pendingId)

    override fun markSentUnconfirmed(
        label: String,
        reason: UnconfirmedReason,
        vin: String,
        pendingId: Long?,
        issuedAtMs: Long,
    ) = StatusMirror.markSentUnconfirmed(context, label, reason, vin, pendingId, issuedAtMs)

    override fun markVerificationResult(label: String, phase: VerificationPhase, vin: String) =
        StatusMirror.markVerificationResult(context, label, phase, vin)

    override fun resolveUncertain(vin: String) = StatusMirror.resolveUncertain(context, vin)

    override fun clearVerification(label: String?, vin: String) =
        StatusMirror.clearVerification(context, label, vin)

    override fun clearTransient(vin: String, reason: String) =
        StatusMirror.clearTransient(context, vin, reason)
}
