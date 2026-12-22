package com.milan.b01.data

import android.content.Context
import android.util.Log
import com.milan.b01.protocol.ControlCommand

/**
 * 待下发指令队列（Room 上的薄封装）。
 *
 * 它只做三件事：落库、改状态、取出待重放的指令。**不碰 WorkManager**——
 * 入队是 `domain` 的事（[com.milan.b01.domain.ExecuteControlCommandUseCase] 与
 * [com.milan.b01.domain.ReplayPendingCommandsUseCase]），
 * 这样数据层不依赖调度器，单测里能用真的 SQLite 验证状态流转，而不需要 WorkManager 测试环境。
 */
class ControlQueue(
    private val context: Context,
    private val database: MilanDatabase = MilanDatabase.get(context),
) {

    private val sessionLedger = ControlQueueSessionLedger(context)

    /** 进程内上次真正 prune 的时间；0 表示本进程还没清过。 */
    @Volatile
    private var lastPruneAtMs = 0L

    private val dao: PendingControlCommandDao
        get() = database.pendingCommands()

    /** 收到指令先落一条 PENDING，拿到 id 之后再入队；id 就是后续 Work 的唯一名。 */
    suspend fun enqueue(
        command: ControlCommand,
        vehicleId: String,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
        preState: String? = null,
        sessionEpoch: Long? = null,
    ): Long {
        val id = dao.insert(
            PendingControlCommand(
                commandType = command.label,
                vehicleId = vehicleId,
                createdAt = nowMs,
                status = ControlQueueStatus.PENDING,
                retryCount = 0,
                preState = preState,
                preStateSource = preStateSourceOf(preState) ?: ControlPreStateSource.UNKNOWN,
                expiresAtMs = ControlCommandTtl.expiresAt(command.key, nowMs),
            ),
        )
        // 行与账本分开写；账本写入失败时 Worker 会按“无会话归属”取消该行，不会误发。
        sessionEpoch?.let { sessionLedger.remember(id, it) }
        return id
    }

    /** 入队时钉住的登录代次；null 表示老版本行或账本缺失，Worker/Replay 必须拒绝发送。 */
    fun sessionEpoch(id: Long): Long? = sessionLedger.epochOf(id)

    /**
     * Worker 真正开始执行；只有行仍是 PENDING 才成功。
     *
     * @return false 表示这行已经被别的 Worker/重投递先一步拿走，调用方必须停止，不能再下发。
     */
    suspend fun markRunning(
        id: Long,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
        preState: String? = null,
    ): Boolean {
        if (id <= 0) return false
        if (!transitionAllowed(id, ControlQueueStatus.RUNNING, "markRunning")) return false
        return dao.setStarted(
            id = id,
            status = ControlQueueStatus.RUNNING,
            startedAtMs = nowMs,
            preState = preState,
            preStateSource = preStateSourceOf(preState),
            nowMs = nowMs,
        ) > 0
    }

    /**
     * 写状态前先过一遍显式迁移表。
     *
     * DAO 的条件 UPDATE 仍然保留：它是并发闸门，负责“谁先写到算谁的”。
     * 这里只负责给非法迁移一个可读的名字，避免所有拒绝都表现为影响 0 行。
     */
    private suspend fun transitionAllowed(id: Long, target: String, action: String): Boolean {
        val row = find(id) ?: return false
        val violation = ControlCommandTransitions.violation(row.status, target)
        if (violation != null) {
            Log.w("Milan", "control transition rejected: $action id=$id $violation")
            return false
        }
        return true
    }

    /**
     * 只有从原始遥测读出的具体 MATCH/MISMATCH 才算 RAW；`UNKNOWN`/null 都只能标记 UNKNOWN。
     *
     * 数据层不 import domain：这里用协议值字符串做映射，避免 data→domain 的反向依赖。
     * markRunning 传 null 表示“不覆盖入队时已记下的来源”。
     */
    private fun preStateSourceOf(preState: String?): String? = when (preState) {
        "MISMATCH", "MATCH" -> ControlPreStateSource.RAW
        "UNKNOWN" -> ControlPreStateSource.UNKNOWN
        null -> null
        else -> ControlPreStateSource.UNKNOWN
    }

    suspend fun find(id: Long): PendingControlCommand? = if (id > 0) dao.findById(id) else null

    suspend fun status(id: Long): String? = find(id)?.status

    /**
     * 只有尚未 claim 的 PENDING 行才会过期；RUNNING 可能已经下发，不能按 TTL 取消。
     *
     * 墙钟回拨后 `nowMs < createdAt`：这行在“未来”入队，按正常 TTL 永远不会过期，
     * 却也不该再被 claim，因此立即视为过期，交给 [expirePending] 收口。
     */
    fun isExpired(row: PendingControlCommand, nowMs: Long = MonotonicWallClock.system.nowMs()): Boolean = row.status == ControlQueueStatus.PENDING &&
        (nowMs < row.createdAt || row.expiresAtMs <= nowMs)

    /**
     * 把单条已过期的 PENDING 行转 EXPIRED。
     *
     * 使用条件 UPDATE，而不是无条件 `markFinished`：如果 Worker 刚好在同一时刻 claim 成
     * RUNNING，这里必须放弃，不能把一条可能已下发的指令改成“过期未下发”。
     */
    suspend fun expireIfPending(id: Long, nowMs: Long = MonotonicWallClock.system.nowMs()): Boolean {
        if (id <= 0) return false
        if (!transitionAllowed(id, ControlQueueStatus.EXPIRED, "expireIfPending")) return false
        val changed = dao.expireIfPending(id, nowMs) > 0
        if (changed) sessionLedger.forget(id)
        return changed
    }

    /**
     * 按 VIN 收口所有已过期的 PENDING 行；返回真正被改写的行 id。
     *
     * 调用方清镜像时必须带其中最后一条 id：收口与清镜像之间用户可能又排了新指令，
     * 不带 id 的 finish 会把新相位一起擦掉。
     */
    suspend fun expirePending(vin: String, nowMs: Long = MonotonicWallClock.system.nowMs()): List<Long> {
        val rows = dao.expiredPending(vin, nowMs)
        val expired = mutableListOf<Long>()
        for (row in rows) {
            if (expireIfPending(row.id, nowMs)) expired += row.id
        }
        return expired
    }

    /**
     * 新进程启动时调用一次：上一进程遗留的 RUNNING 行不会再有终态写入，转 UNCERTAIN
     * 交给车况裁决。不能转 PENDING——指令可能已经下发，重放会变成第二次控车。
     *
     * [beforeMs] 是进程启动时刻；只恢复在那之前已经开始的行，避免把本进程刚拉起、
     * 正在正常执行的 Worker 误标成 UNCERTAIN。
     */
    suspend fun recoverRunningOnProcessStart(beforeMs: Long = MonotonicWallClock.system.nowMs()): Int = dao.recoverRunningOnProcessStart(beforeMs)

    /** 与 [recoverRunningOnProcessStart] 同一筛选：启动恢复前先取回这些行，用于同步展示镜像。 */
    suspend fun runningStartedBefore(beforeMs: Long): List<PendingControlCommand> = dao.runningStartedBefore(beforeMs)

    /**
     * 尝试把行收口到终态。
     *
     * @return 是否真正写进数据库。并发裁决/迟到回执可能已经先一步结了案，
     * 调用方必须用返回值决定要不要再写事件账本和镜像，不能假定自己一定赢。
     */
    suspend fun markFinished(id: Long, status: String): Boolean {
        if (id <= 0) return false
        if (!transitionAllowed(id, status, "markFinished")) return false
        // 已过期/已取消的行不允许再被迟到路径改写终态（见 setStatusUnlessClosed）。
        // 只有真正写进去才忘掉账本：并发 claim 把行改成 RUNNING 时，这条 UPDATE 会落空，
        // 不能顺手把它的会话归属抹掉，否则 Worker 下一次读账本会误判成“无归属”而取消。
        val changed = dao.setStatusUnlessClosed(id, status)
        if (changed > 0) sessionLedger.forget(id)
        return changed > 0
    }

    /**
     * 只收口仍为 PENDING 的行。
     *
     * 用于 Replay / 重试耗尽这类“基于查询结果做决定”的路径：查出来时是 PENDING，
     * 不代表写回时还是。Worker 若已 claim 成 RUNNING，这里必须返回 false 并让调用方
     * 放弃镜像写入，不能把一条可能已发出的指令改成“未下发”。
     */
    suspend fun finishIfPending(id: Long, status: String): Boolean {
        if (id <= 0) return false
        if (!transitionAllowed(id, status, "finishIfPending")) return false
        val changed = dao.setStatusIfPending(id, status)
        if (changed > 0) sessionLedger.forget(id)
        return changed > 0
    }

    /**
     * 执行被中断且结果未知：停在 `UNCERTAIN` 等遥测裁决。
     *
     * 与 `FAILED` 的区别只有一个字，但对用户是两件事：FAILED 是"确定没成，可以立刻重试"，
     * UNCERTAIN 是"可能已经成了，重试会下发两次"。门锁/后备箱这类动作重两次就是事故。
     *
     * @return 是否真正从 PENDING/RUNNING 迁入；终态行返回 false，调用方不得再写事件账本。
     */
    suspend fun markUncertain(id: Long): Boolean = if (id > 0 && transitionAllowed(id, ControlQueueStatus.UNCERTAIN, "markUncertain")) {
        dao.setStatusIfActive(id, ControlQueueStatus.UNCERTAIN) > 0
    } else {
        false
    }

    /** 待裁决的行（按车架号过滤，按入队顺序）。 */
    suspend fun uncertain(vin: String, limit: Int = MAX_ADJUDICATE_PER_RUN): List<PendingControlCommand> = dao.uncertain(vin, limit)

    suspend fun uncertainCount(vin: String): Int = dao.uncertainCount(vin)

    /**
     * 已知发出/受理、但没有拿到执行证据：停在 `SENT_UNCONFIRMED` 等遥测裁决。
     *
     * 与 `UNCERTAIN` 的区别是"确定发出过"：UNCERTAIN 是根本不知道发没发出去，
     * SENT_UNCONFIRMED 是平台已经收下（或至少请求已送达），只是车端没回执行结果。
     * 两者都不进重放集合——都可能已经执行，补发就是第二次下发。
     *
     * @return 是否真正从 PENDING/RUNNING 迁入；终态行返回 false，调用方不得再写事件账本。
     */
    suspend fun markSentUnconfirmed(id: Long): Boolean = if (id > 0 && transitionAllowed(id, ControlQueueStatus.SENT_UNCONFIRMED, "markSentUnconfirmed")) {
        dao.setStatusIfActive(id, ControlQueueStatus.SENT_UNCONFIRMED) > 0
    } else {
        false
    }

    /** 全部待裁决的行：UNCERTAIN + SENT_UNCONFIRMED（按车架号过滤）。 */
    suspend fun awaitingAdjudication(vin: String, limit: Int = MAX_ADJUDICATE_PER_RUN): List<PendingControlCommand> = dao.awaitingAdjudication(vin, limit)

    suspend fun awaitingAdjudicationCount(vin: String): Int = dao.awaitingAdjudicationCount(vin)

    /**
     * 一次真实发送失败后的重试计数；只有 Worker 真正执行过才调用。
     *
     * @return true 表示已经离开 PENDING（达到上限转 FAILED，或超过硬 TTL 转 EXPIRED），
     * 调用方不要再 `Result.retry()`。
     */
    suspend fun markRetry(
        id: Long,
        maxRetry: Int = MAX_RETRY,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
    ): Boolean {
        if (id <= 0) return true
        val updated = dao.markRetry(id, maxRetry, nowMs)
        // 0 行表示行已被另一条路径取消/删除，或已不在 PENDING/RUNNING：
        // 这轮 Work 已经没有可推进的对象，必须显式结束，不能再 Result.retry() 空转。
        if (updated == 0) return true
        return find(id)?.status != ControlQueueStatus.PENDING
    }

    /**
     * 收口本轮 VIN 下“重试次数已耗尽但仍是 PENDING”的遗留行。
     *
     * SQL 先按 VIN 过滤，再在代码里按账本核对会话归属：
     * - 属于当前会话的行 → `FAILED`（调用方可以给当前界面一个“重试次数已用尽”的终态）；
     * - 属于旧会话的行 → `CANCELLED`，不返回给界面，避免旧会话的失败文案刷到新会话。
     *
     * 不能再用全局 `UPDATE ... WHERE status='PENDING' AND retryCount>=...`：它不按 VIN/代次
     * 过滤，会把上一会话的遗留行一起改 FAILED，随后镜像又可能写到当前 VIN。
     *
     * @return 当前会话里真正被收口为 FAILED 的行 id；调用方用它清对应镜像相位，
     * 不能不带 pendingId 地清，否则会误清这段时间里新排队的指令。
     */
    suspend fun closeExhausted(
        vin: String,
        expectedEpoch: Long,
        maxRetry: Int = MAX_RETRY,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
    ): List<Long> {
        val rows = dao.exhaustedPending(vin, maxRetry, nowMs)
        val failed = mutableListOf<Long>()
        for (row in rows) {
            if (sessionEpoch(row.id) != expectedEpoch) {
                finishIfPending(row.id, ControlQueueStatus.CANCELLED)
            } else {
                // 并发裁决/Worker claim 可能已经先把它推进了；只有本次真正写成 FAILED 才返回。
                if (finishIfPending(row.id, ControlQueueStatus.FAILED)) failed += row.id
            }
        }
        return failed
    }

    suspend fun pendingForReplay(
        vin: String,
        maxRetry: Int = MAX_RETRY,
        limit: Int = 1,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
    ): List<PendingControlCommand> = dao.pendingForReplay(vin, maxRetry, limit, nowMs)

    suspend fun activeCount(
        vin: String,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
    ): Int = dao.activeCount(vin, nowMs, unresolvedCutoff(nowMs))

    /** 后入队的 Worker 是否必须给更早的活动行让路；已过期的 PENDING 不算活动行。 */
    suspend fun earlierActiveCount(
        vin: String,
        id: Long,
        createdAt: Long,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
    ): Int = dao.earlierActiveCount(vin, id, createdAt, nowMs, unresolvedCutoff(nowMs))

    /**
     * 真正在途（不含 PENDING）的数量；超过 [UNRESOLVED_ACTIVE_WINDOW_MS] 仍未裁决的行
     * 不再计入，否则一条永远等不到遥测的旧指令会挡死后续所有控车直到 7 天 prune。
     */
    suspend fun inFlightCount(
        vin: String,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
    ): Int = dao.inFlightCount(vin, nowMs, unresolvedCutoff(nowMs))

    /**
     * 当前最靠前的一条活动行，用于把展示镜像从数据库反推回来。
     *
     * “活动”与 [activeCount] 同一口径：RUNNING、未过期的 PENDING、15 分钟内未裁决的
     * UNCERTAIN/SENT_UNCONFIRMED。取最新一条而不是最早一条：后入队的指令已经覆盖了
     * 前一条的展示语义，镜像应该跟最后一条走。
     */
    suspend fun activeRow(
        vin: String,
        nowMs: Long = MonotonicWallClock.system.nowMs(),
    ): PendingControlCommand? = dao.activeRow(vin, nowMs, unresolvedCutoff(nowMs))

    private fun unresolvedCutoff(nowMs: Long): Long = nowMs - UNRESOLVED_ACTIVE_WINDOW_MS

    suspend fun all(): List<PendingControlCommand> = dao.all()

    /** 终态行只留 [FINISHED_TTL_MS]，超期清掉，避免表随时间无限增长。 */
    suspend fun prune(nowMs: Long = MonotonicWallClock.system.nowMs()) {
        dao.deleteFinishedBefore(nowMs - FINISHED_TTL_MS)
    }

    /**
     * 进程内节流版 [prune]：补发可能被 `onResume` 高频调用，不能每次恢复都发一条 DELETE。
     * 首次调用与距上次超过 [PRUNE_INTERVAL_MS] 才真正清；终态 TTL 是 7 天，一天一次足够。
     */
    suspend fun pruneIfDue(
        nowMs: Long = MonotonicWallClock.system.nowMs(),
        minIntervalMs: Long = PRUNE_INTERVAL_MS,
    ) {
        val last = lastPruneAtMs
        if (last != 0L && nowMs - last < minIntervalMs) return
        // 成功后才记时间：DELETE 失败时下一次调用还能重试，不会被 24 小时节流挡住。
        prune(nowMs)
        lastPruneAtMs = nowMs
    }

    /** 退出登录/清空缓存时一并清掉：换账号后重放旧账号的指令是危险的。 */
    suspend fun clear() {
        dao.clear()
        sessionLedger.clear()
    }

    companion object {
        /** 单条指令最多补发 3 次。再多也没有意义：多半是密码失效或车端离线。 */
        const val MAX_RETRY = 3

        /** 一轮最多裁决 20 条：裁决要读遥测，条数与取数成本无关，纯粹是为了不长时间占着 Worker。 */
        const val MAX_ADJUDICATE_PER_RUN = 20

        /** 一条待裁决行最多挡后续控车 15 分钟；与界面的 UNCERTAIN 展示 TTL 对齐。 */
        const val UNRESOLVED_ACTIVE_WINDOW_MS = 15L * 60 * 1000

        private const val FINISHED_TTL_MS = 7L * 24 * 60 * 60 * 1000

        /** 补发路径的清表间隔；终态 TTL 是 7 天，一天清一次不会积压。 */
        private const val PRUNE_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}
