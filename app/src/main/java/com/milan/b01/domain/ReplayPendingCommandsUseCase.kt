package com.milan.b01.domain

import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.VerificationPhase
import com.milan.b01.protocol.ControlCommands

/** 一轮重放的结果，只用于日志与测试断言。 */
data class ReplayResult(
    val requeued: Int,
    val candidates: Int,
    /** 非空表示这一轮被"正在执行中的指令"挡住了，值为那条指令名。 */
    val blockedByRunning: String? = null,
)

/**
 * 补发"已排队但没跑起来"的控车指令。
 *
 * 触发点三个（都不需要网络，只是把 Work 重新排进 WorkManager）：
 * 1. 回到前台（`MainActivity.onResume`）：用户点了磁贴但没反应，最可能的下一个动作就是打开 App；
 * 2. `StatusRefreshWorker`（15 分钟一次）：App 长期不进前台时的兜底；
 * 3. 连通性恢复：**未做**，理由见文档——它需要常驻的 `ConnectivityManager` 回调与额外权限，
 *    而 WorkManager 本身就有联网约束与重试，收益和"回前台 + 定时"重叠。
 *
 * 三条硬规则：
 * - 只碰 `PENDING`（RUNNING 代表可能已经下发，重发会变成"解锁两次"）；
 * - `retryCount < 3`：已经补发三次还不行，多半是密码失效或车端离线，继续发只是打扰；
 * - 有指令正在执行时**整轮跳过**：控车不是幂等操作，不能和正在等回执的那条并发。
 */
class ReplayPendingCommandsUseCase(
    private val mirror: ControlMirror,
    private val session: SessionRepository,
    private val queue: ControlQueue,
    private val backgroundTasks: BackgroundTasks,
    private val surfaceNotifier: SurfaceNotifier,
) {

    suspend fun execute(nowMs: Long = System.currentTimeMillis()): ReplayResult {
        val stored = session.snapshot() ?: return ReplayResult(requeued = 0, candidates = 0)
        val vin = stored.selectedVin
        if (vin.isBlank()) return ReplayResult(requeued = 0, candidates = 0)
        val sessionEpoch = stored.sessionEpoch

        // 先把硬 TTL 到期的 PENDING 收口，再读镜像/活动行。否则镜像里的“已排队”
        // 会让这里提前返回，过期行永远轮不到清理，按钮也会被一个不会再下发的动作挡住。
        val expired = queue.expirePending(vin, nowMs)
        if (expired.isNotEmpty() && queue.activeCount(vin, nowMs) == 0) {
            mirror.finish(
                "排队指令已过期，未下发",
                vin,
                failed = true,
                pendingId = expired.last(),
            )
            surfaceNotifier.publish(SurfaceEvent.Refresh("expired-queue"))
        }

        mirror.peek()?.takeIf { it.vin == vin }?.pendingLabel?.let { running ->
            return ReplayResult(requeued = 0, candidates = 0, blockedByRunning = running)
        }
        // 已发出、待确认的指令可能已经执行：这时补发任何 PENDING 都可能和它撞车。
        mirror.peek()?.takeIf { it.vin == vin }
            ?.verification?.takeIf { it.phase == VerificationPhase.WAITING }?.let { waiting ->
                return ReplayResult(requeued = 0, candidates = 0, blockedByRunning = waiting.label)
            }

        // 终态行顺手清理；按进程内节流，`onResume` 不会每次都发 DELETE。
        queue.pruneIfDue(nowMs)

        // 没有活动行直接返回：下面四条维护/补发查询都省掉。终态清理由上面的 pruneIfDue 兜住，
        // 真正清理窗口是 7 天，没必要让每次回前台都为一张空表跑 UPDATE/SELECT。
        if (queue.activeCount(vin, nowMs) == 0) {
            return ReplayResult(requeued = 0, candidates = 0)
        }

        // 重试耗尽但仍是 PENDING 的老行先按 VIN + 会话收口。只把当前会话真正失败的行
        // 交给界面；旧会话行只落 CANCELLED，绝不把旧失败文案刷到当前 VIN。
        val exhaustedFailures = queue.closeExhausted(vin, sessionEpoch, nowMs = nowMs)
        if (exhaustedFailures.isNotEmpty()) {
            val live = session.snapshot()
            if (live?.sessionEpoch == sessionEpoch && live.selectedVin == vin) {
                // 队列行已经 FAILED，但镜像里的“已排队”不会自己消失，会一直禁按钮到 TTL。
                // 带 pendingId：只清这次真正收口的那条相位；若用户已经排了新指令，
                // ControlPhaseIdentity 会拒绝旧 id，不会把新的“已排队”擦掉。
                mirror.finish(
                    "排队指令重试次数已用尽，请重新操作",
                    vin,
                    failed = true,
                    pendingId = exhaustedFailures.last(),
                )
            }
        }

        // 数据库是权威闸门：镜像可能已被别的进程清掉，不能只看 pendingLabel。
        if (queue.inFlightCount(vin) > 0) {
            return ReplayResult(requeued = 0, candidates = 0, blockedByRunning = "已有控车指令在途")
        }

        // **一轮只放一条**：不同 pendingId 的 unique work 之间没有互斥，
        // 一次取 20 条等于允许 20 条解锁/后备箱并发下发。
        val rows = queue.pendingForReplay(vin, limit = 1, nowMs = nowMs)
        if (rows.isEmpty()) return ReplayResult(requeued = 0, candidates = 0)

        var requeued = 0
        var firstLabel: String? = null
        var firstExpiresAtMs = 0L
        var firstPendingId = 0L
        for (row in rows) {
            // 先核对会话归属，再做任何本地副作用（包括 commandType 失效时的 mirror.finish）：
            // 旧会话的未知指令也绝不能把“已排队指令已失效”写进新会话的镜像。
            if (queue.sessionEpoch(row.id) != sessionEpoch) {
                queue.finishIfPending(row.id, ControlQueueStatus.CANCELLED)
                continue
            }
            // 账本读完后用户仍可能刚好重登/切车；入队 Work 和 mirror 前再读一次当前会话。
            val live = session.snapshot()
            if (live == null || live.sessionEpoch != sessionEpoch || live.selectedVin != vin) {
                queue.finishIfPending(row.id, ControlQueueStatus.CANCELLED)
                continue
            }
            val command = ControlCommands.resolve(row.commandType)
            if (command == null) {
                // 指令表改过名（比如"极速降温"被替换）：这条永远不可能执行成功，直接结案。
                // 先 conditionally 收口：若 Worker 已 claim 成 RUNNING，不能再写镜像说“已失效”。
                if (!queue.finishIfPending(row.id, ControlQueueStatus.FAILED)) continue
                // 行收口了，镜像不能还挂“已排队”，否则按钮会假性禁用。
                mirror.finish(
                    "已排队指令已失效，请重新操作",
                    row.vehicleId,
                    failed = true,
                    pendingId = row.id,
                )
                continue
            }
            // 不在这里自增 retryCount：计数只属于 Worker 真正发送后的失败，
            // 否则 Work 还没被调度就先把次数耗光。
            backgroundTasks.enqueueControl(row.id, command.label)
            requeued++
            if (firstLabel == null) {
                firstLabel = command.label
                firstExpiresAtMs = row.expiresAtMs
                firstPendingId = row.id
            }
        }

        if (requeued > 0) {
            // 补发之后界面必须说"已排队"，否则小组件看起来像什么都没发生。
            // queue 自己 commit，桌面由 ControlStateStore 统一通知。
            firstLabel?.let {
                mirror.queue(
                    label = it,
                    vin = vin,
                    ttlMs = (firstExpiresAtMs - System.currentTimeMillis()).coerceAtLeast(1L),
                    pendingId = firstPendingId,
                )
            }
        }
        return ReplayResult(requeued = requeued, candidates = rows.size)
    }
}
