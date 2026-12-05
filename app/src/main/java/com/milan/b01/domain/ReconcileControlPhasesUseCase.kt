package com.milan.b01.domain

import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase
import kotlinx.coroutines.CancellationException

/**
 * 从队列活动行反推展示相位。
 *
 * 之前 `StatusSnapshot` 里的 pending/queued/uncertain/verification 是一份**独立维护**的
 * SharedPreferences 缓存：DB 被清、进程重启、或某条收尾路径漏写时，镜像会停在旧相位，
 * 而按钮已经被 `activeCount` 挡住——用户看到的是“一直执行中/一直排队”，点不动也消不掉。
 *
 * 这个 UseCase 把 DB 当事实源：
 * - 有活动行且不是当前展示的那条 → 按行状态重建相位；
 * - 没有活动行但镜像还有 transient → 清掉孤儿相位（终态卡片保留）。
 *
 * 调用点只在车况刷新链路与进程启动：它们本来就是“重新读真值”的时机，
 * 不在每次点击里加 DB 查询。
 */
class ReconcileControlPhasesUseCase(
    private val mirror: ControlMirror,
    private val queue: ControlQueue,
    private val session: SessionRepository,
) {

    suspend fun execute(nowMs: Long = System.currentTimeMillis()): ReconcileResult {
        val stored = try {
            session.snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return ReconcileResult.NONE
        val vin = stored.selectedVin.trim()
        if (vin.isBlank()) return ReconcileResult.NONE

        val snapshot = mirror.peek()
        val active = queue.activeRow(vin, nowMs)
        if (active == null) {
            // 除了可见相位，activeId 本身也可能是孤儿：队列表被清/整表 prune 后 SQLite
            // 自增 id 会从头开始，旧 activeId 会把新命令的较小 id 判成“更老”而拒绝展示。
            // 没有活动行就没有任何理由继续钉着这个 id。
            val staleId = snapshot?.activeControlId ?: 0L
            if (snapshot?.hasTransientPhase() == true || staleId > 0L) {
                mirror.clearTransient(vin, "no-active-row")
                return ReconcileResult.CLEARED
            }
            return ReconcileResult.NONE
        }
        val staleActiveId = snapshot?.activeControlId ?: 0L
        if (staleActiveId > active.id) {
            // SQLite 整表清空后自增 id 可能回落；旧的大 id 不能把当前这条新行挡在 canWrite 外。
            mirror.clearTransient(vin, "stale-active-id")
        }
        if (snapshot?.activeControlId == active.id) return ReconcileResult.NONE

        when (active.status) {
            ControlQueueStatus.PENDING -> mirror.queue(
                label = active.commandType,
                vin = vin,
                ttlMs = (active.expiresAtMs - nowMs).coerceAtLeast(1L),
                pendingId = active.id,
            )

            ControlQueueStatus.RUNNING -> mirror.begin(active.commandType, vin, active.id)

            ControlQueueStatus.UNCERTAIN -> mirror.markUncertain(active.commandType, vin, active.id)

            ControlQueueStatus.SENT_UNCONFIRMED -> mirror.markSentUnconfirmed(
                label = active.commandType,
                reason = UnconfirmedReason.NO_CONFIRMATION,
                vin = vin,
                pendingId = active.id,
            )

            else -> return ReconcileResult.NONE
        }
        return ReconcileResult.REBUILT
    }
}

enum class ReconcileResult {
    /** DB 与镜像一致，什么都没做。 */
    NONE,

    /** 镜像有 transient，但 DB 已经没有活动行：清掉孤儿相位。 */
    CLEARED,

    /** DB 有活动行，按它重建了镜像相位。 */
    REBUILT,
}

/** 只有“还没结案”的相位算 transient；终态卡片是用户还要看到的结果。 */
private fun StatusSnapshot.hasTransientPhase(): Boolean =
    pendingLabel != null ||
        queuedLabel != null ||
        uncertainLabel != null ||
        verification?.phase == VerificationPhase.WAITING
