package com.milan.b01.domain

import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationPhase

/** 一次裁决的结果，用于日志与单测断言。 */
data class AdjudicationReport(
    /** 本轮的候选条数（UNCERTAIN + SENT_UNCONFIRMED 行）。 */
    val candidates: Int = 0,
    /** 被遥测证明已执行。 */
    val executed: Int = 0,
    /** 窗口耗尽仍无证据，按未生效结案。 */
    val failed: Int = 0,
    /** 已发出，但该指令没有可对照遥测，无法证明执行。 */
    val unverified: Int = 0,
    /** 仍在等下一份车况。 */
    val remaining: Int = 0,
) {
    val changed: Boolean get() = executed + failed + unverified > 0

    companion object {
        val NONE = AdjudicationReport()
    }
}

/**
 * 用一份**新鲜车况**裁决所有"发了但不知道结果"的指令。
 *
 * 调用时机只有一处：车况快照成功写入之后（[com.milan.b01.domain.RefreshVehicleStatusUseCase]）。
 * 放在那条链路上而不是各自复制，是因为三个入口（15 分钟周期任务、首页 30 秒轮询、
 * 小组件点刷新）都会经过它——裁决的时效性应该由"多久能看到新车况"决定，而不是由"哪个后台任务醒了"决定。
 *
 * 裁决用的是**原始遥测**（`observed`）而不是叠加了乐观状态的 `effective`：
 * 用后者会自我确认——乐观映射把"上锁"写成已上锁，于是每次取消都"成功"。
 */
class AdjudicateUncertainCommandsUseCase(
    private val mirror: ControlMirror,
    private val queue: ControlQueue,
    private val windowMs: Long = ADJUDICATION_WINDOW_MS,
    /** 事件账本；测试可不传。裁决改判时覆盖同一条事件，不新增一次操作。 */
    private val events: ControlEventStore? = null,
    /** 生产传入；裁决循环内再核对一次会话，防止写事件/镜像时已经换号。 */
    private val session: SessionRepository? = null,
) {

    suspend fun execute(
        status: VehicleStatus,
        nowMs: Long = System.currentTimeMillis(),
        sessionEpoch: Long? = null,
    ): AdjudicationReport {
        // 没有车架号就没有可对照的车辆，宁可让行继续等，也不要拿别的车来结案。
        val vin = status.vin
        if (vin.isBlank()) return AdjudicationReport.NONE
        // 绝大多数刷新都没有待裁决的行：先花一条 COUNT 查询把它们挡掉，
        // 否则每次 30 秒轮询都要把整张表的待裁决行读进内存。
        val pending = queue.awaitingAdjudicationCount(vin)
        if (pending == 0) return AdjudicationReport.NONE

        val rows = queue.awaitingAdjudication(vin, ControlQueue.MAX_ADJUDICATE_PER_RUN)
        var executed = 0
        var failed = 0
        var unverified = 0
        for (row in rows) {
            // 旧会话的待裁决行不能拿新会话的车况结案，更不能把事件/镜像写进新账号。
            if (sessionEpoch != null &&
                (queue.sessionEpoch(row.id) != sessionEpoch || !sessionStillExpected(sessionEpoch))
            ) {
                queue.markFinished(row.id, ControlQueueStatus.CANCELLED)
                continue
            }
            val wasSentUnconfirmed = row.status == ControlQueueStatus.SENT_UNCONFIRMED
            val next = if (wasSentUnconfirmed) {
                ControlAdjudication.resolveSentUnconfirmed(
                    commandLabel = row.commandType,
                    issuedAtMs = ControlAdjudication.issuedAtOf(row),
                    status = status,
                    nowMs = nowMs,
                    windowMs = windowMs,
                    preState = row.preState,
                    preStateSource = row.preStateSource,
                )
            } else {
                ControlAdjudication.resolve(
                    commandLabel = row.commandType,
                    issuedAtMs = ControlAdjudication.issuedAtOf(row),
                    status = status,
                    nowMs = nowMs,
                    windowMs = windowMs,
                    preState = row.preState,
                    preStateSource = row.preStateSource,
                )
            } ?: continue
            // 两个刷新可能同时在裁决同一行（首页轮询 / Worker 补拉 / 小组件刷新）：
            // 只有一个能把行写成终态，另一个的 markFinished 会落空。落空者若继续写
            // 事件账本/镜像，就会把已经确认的 EXECUTED 翻成 FAILED。
            if (!queue.markFinished(row.id, next)) continue
            when (next) {
                ControlQueueStatus.EXECUTED -> {
                    executed++
                    events?.recordBestEffort(
                        pendingId = row.id,
                        vehicleId = row.vehicleId,
                        commandType = row.commandType,
                        outcome = ControlEventOutcome.CONFIRMED,
                        // 统计窗口按“操作发生时间”算，不按结案时间；否则跨窗口边界的指令
                        // 会被算到下一期，和用户的直觉相反。
                        atMs = row.createdAt,
                    )
                    clearVerification(row.commandType, vin)
                }

                ControlQueueStatus.FAILED -> {
                    failed++
                    events?.recordBestEffort(
                        pendingId = row.id,
                        vehicleId = row.vehicleId,
                        commandType = row.commandType,
                        outcome = ControlEventOutcome.FAILED,
                        atMs = row.createdAt,
                    )
                    mirror.markVerificationResult(
                        row.commandType,
                        VerificationPhase.FAILED,
                        vin,
                    )
                }

                ControlQueueStatus.UNVERIFIED -> {
                    unverified++
                    events?.recordBestEffort(
                        pendingId = row.id,
                        vehicleId = row.vehicleId,
                        commandType = row.commandType,
                        outcome = ControlEventOutcome.UNCONFIRMED,
                        atMs = row.createdAt,
                    )
                    mirror.markVerificationResult(
                        row.commandType,
                        VerificationPhase.UNVERIFIED,
                        vin,
                    )
                }
            }
        }

        // 界面上的"结果确认中"只在最后一条结案后才撤：还剩一条时按钮就该继续置灰。
        val remaining = queue.awaitingAdjudicationCount(vin)
        if (remaining == 0) mirror.resolveUncertain(vin)
        return AdjudicationReport(
            candidates = pending,
            executed = executed,
            failed = failed,
            unverified = unverified,
            remaining = remaining,
        )
    }

    /** 裁决循环里再读一次会话；测试无 session 时只靠队列账本（不额外阻断）。 */
    private suspend fun sessionStillExpected(epoch: Long): Boolean {
        val live = session ?: return true
        return live.snapshot()?.sessionEpoch == epoch
    }

    /** 只清掉与这条指令对应的记录，避免把刚发出的下一条的"待确认"一起清掉。 */
    private fun clearVerification(label: String, vin: String) {
        mirror.clearVerification(label, vin)
    }
}
