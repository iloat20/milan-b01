package com.milan.b01.domain

import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.PendingControlCommand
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
                // 孤儿待确认：clearTransient 不动 verification 槽，而 Adjudicate 只按 DB 行裁决，
                // 行没了就永远不会结案它；留着它，mirrorBlockReason 会拒绝所有新指令，
                // 最长卡满 VERIFICATION_TTL_MS（30 分钟）。只有确认没有任何行还在等裁决才清。
                if (snapshot?.verification?.phase == VerificationPhase.WAITING &&
                    queue.awaitingAdjudicationCount(vin) == 0
                ) {
                    mirror.clearVerification(null, vin)
                }
                return ReconcileResult.CLEARED
            }
            return ReconcileResult.NONE
        }
        val staleActiveId = snapshot?.activeControlId ?: 0L
        if (staleActiveId > active.id) {
            // SQLite 整表清空后自增 id 可能回落；旧的大 id 不能把当前这条新行挡在 canWrite 外。
            mirror.clearTransient(vin, "stale-active-id")
        }
        // P1：不能仅凭 activeId 相等就短路。同 id 但镜像相位落后于 DB 状态（进程在 DB 提交与
        // 镜像写入之间被杀）时，必须按 DB 行状态重建；槽位缺失、标签不符、相位错档都算不一致。
        if (snapshot != null &&
            snapshot.activeControlId == active.id &&
            phaseConsistent(snapshot, active)
        ) {
            return ReconcileResult.NONE
        }

        // 重建时 effect 的 TTL 锚点用行内真实下发时刻；老行缺失时退回入队时刻。
        val anchorMs = active.startedAtMs ?: active.createdAt
        when (active.status) {
            ControlQueueStatus.PENDING -> mirror.queue(
                label = active.commandType,
                vin = vin,
                ttlMs = (active.expiresAtMs - nowMs).coerceAtLeast(1L),
                pendingId = active.id,
            )

            ControlQueueStatus.RUNNING -> mirror.begin(
                label = active.commandType,
                vin = vin,
                pendingId = active.id,
                issuedAtMs = anchorMs,
            )

            ControlQueueStatus.UNCERTAIN -> mirror.markUncertain(active.commandType, vin, active.id)

            ControlQueueStatus.SENT_UNCONFIRMED -> mirror.markSentUnconfirmed(
                label = active.commandType,
                reason = UnconfirmedReason.NO_CONFIRMATION,
                vin = vin,
                pendingId = active.id,
                issuedAtMs = anchorMs,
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

/**
 * 镜像相位是否与 DB 活动行同阶段。映射：PENDING→queued、RUNNING→pending、
 * UNCERTAIN→uncertain、SENT_UNCONFIRMED→verification WAITING。槽位缺失或标签
 * 不符都返回 false（交回 [ReconcileControlPhasesUseCase] 重建）。
 */
private fun phaseConsistent(snapshot: StatusSnapshot, active: PendingControlCommand): Boolean {
    val label = active.commandType
    return when (active.status) {
        ControlQueueStatus.PENDING -> snapshot.queuedLabel == label
        ControlQueueStatus.RUNNING -> snapshot.pendingLabel == label
        ControlQueueStatus.UNCERTAIN -> snapshot.uncertainLabel == label
        ControlQueueStatus.SENT_UNCONFIRMED -> snapshot.verification?.let {
            it.phase == VerificationPhase.WAITING && it.label == label
        } == true
        else -> true
    }
}

/** 只有“还没结案”的相位算 transient；终态卡片是用户还要看到的结果。 */
private fun StatusSnapshot.hasTransientPhase(): Boolean =
    pendingLabel != null ||
        queuedLabel != null ||
        uncertainLabel != null ||
        verification?.phase == VerificationPhase.WAITING
