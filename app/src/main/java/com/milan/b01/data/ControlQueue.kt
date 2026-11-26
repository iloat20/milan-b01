package com.milan.b01.data

import android.content.Context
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
        nowMs: Long = System.currentTimeMillis(),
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
        nowMs: Long = System.currentTimeMillis(),
        preState: String? = null,
    ): Boolean {
        if (id <= 0) return false
        return dao.setStarted(id, ControlQueueStatus.RUNNING, nowMs, preState) > 0
    }

    suspend fun find(id: Long): PendingControlCommand? = if (id > 0) dao.findById(id) else null

    /**
     * 新进程启动时调用一次：上一进程遗留的 RUNNING 行不会再有终态写入，转 UNCERTAIN
     * 交给车况裁决。不能转 PENDING——指令可能已经下发，重放会变成第二次控车。
     *
     * [beforeMs] 是进程启动时刻；只恢复在那之前已经开始的行，避免把本进程刚拉起、
     * 正在正常执行的 Worker 误标成 UNCERTAIN。
     */
    suspend fun recoverRunningOnProcessStart(beforeMs: Long = System.currentTimeMillis()): Int =
        dao.recoverRunningOnProcessStart(beforeMs)

    /** 与 [recoverRunningOnProcessStart] 同一筛选：启动恢复前先取回这些行，用于同步展示镜像。 */
    suspend fun runningStartedBefore(beforeMs: Long): List<PendingControlCommand> =
        dao.runningStartedBefore(beforeMs)

    suspend fun markFinished(id: Long, status: String) {
        if (id > 0) {
            dao.setStatus(id, status)
            sessionLedger.forget(id)
        }
    }

    /**
     * 执行被中断且结果未知：停在 `UNCERTAIN` 等遥测裁决。
     *
     * 与 `FAILED` 的区别只有一个字，但对用户是两件事：FAILED 是"确定没成，可以立刻重试"，
     * UNCERTAIN 是"可能已经成了，重试会下发两次"。门锁/后备箱这类动作重两次就是事故。
     */
    suspend fun markUncertain(id: Long) {
        if (id > 0) dao.setStatus(id, ControlQueueStatus.UNCERTAIN)
    }

    /** 待裁决的行（按车架号过滤，按入队顺序）。 */
    suspend fun uncertain(vin: String, limit: Int = MAX_ADJUDICATE_PER_RUN): List<PendingControlCommand> =
        dao.uncertain(vin, limit)

    suspend fun uncertainCount(vin: String): Int = dao.uncertainCount(vin)

    /**
     * 已知发出/受理、但没有拿到执行证据：停在 `SENT_UNCONFIRMED` 等遥测裁决。
     *
     * 与 `UNCERTAIN` 的区别是"确定发出过"：UNCERTAIN 是根本不知道发没发出去，
     * SENT_UNCONFIRMED 是平台已经收下（或至少请求已送达），只是车端没回执行结果。
     * 两者都不进重放集合——都可能已经执行，补发就是第二次下发。
     */
    suspend fun markSentUnconfirmed(id: Long) {
        if (id > 0) dao.setStatus(id, ControlQueueStatus.SENT_UNCONFIRMED)
    }

    /** 全部待裁决的行：UNCERTAIN + SENT_UNCONFIRMED（按车架号过滤）。 */
    suspend fun awaitingAdjudication(vin: String, limit: Int = MAX_ADJUDICATE_PER_RUN): List<PendingControlCommand> =
        dao.awaitingAdjudication(vin, limit)

    suspend fun awaitingAdjudicationCount(vin: String): Int = dao.awaitingAdjudicationCount(vin)

    /**
     * 一次真实发送失败后的重试计数；只有 Worker 真正执行过才调用。
     *
     * @return true 表示已经达到上限并落 FAILED，调用方不要再 `Result.retry()`。
     */
    suspend fun markRetry(id: Long, maxRetry: Int = MAX_RETRY): Boolean {
        if (id <= 0) return true
        dao.markRetry(id, maxRetry)
        return find(id)?.status == ControlQueueStatus.FAILED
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
     * @return 当前会话里被收口为 FAILED 的行数
     */
    suspend fun closeExhausted(
        vin: String,
        expectedEpoch: Long,
        maxRetry: Int = MAX_RETRY,
    ): Int {
        val rows = dao.exhaustedPending(vin, maxRetry)
        var currentFailures = 0
        for (row in rows) {
            if (sessionEpoch(row.id) != expectedEpoch) {
                markFinished(row.id, ControlQueueStatus.CANCELLED)
            } else {
                markFinished(row.id, ControlQueueStatus.FAILED)
                currentFailures++
            }
        }
        return currentFailures
    }

    suspend fun pendingForReplay(
        vin: String,
        maxRetry: Int = MAX_RETRY,
        limit: Int = 1,
    ): List<PendingControlCommand> = dao.pendingForReplay(vin, maxRetry, limit)

    suspend fun activeCount(vin: String): Int = dao.activeCount(vin)

    /** 后入队的 Worker 是否必须给更早的活动行让路。 */
    suspend fun earlierActiveCount(vin: String, id: Long, createdAt: Long): Int =
        dao.earlierActiveCount(vin, id, createdAt)

    /** 真正在途（不含 PENDING）的数量：用于判断是否还有可能已经下发的指令。 */
    suspend fun inFlightCount(vin: String): Int = dao.inFlightCount(vin)

    suspend fun all(): List<PendingControlCommand> = dao.all()

    /** 终态行只留 [FINISHED_TTL_MS]，超期清掉，避免表随时间无限增长。 */
    suspend fun prune(nowMs: Long = System.currentTimeMillis()) {
        dao.deleteFinishedBefore(nowMs - FINISHED_TTL_MS)
    }

    /**
     * 进程内节流版 [prune]：补发可能被 `onResume` 高频调用，不能每次恢复都发一条 DELETE。
     * 首次调用与距上次超过 [PRUNE_INTERVAL_MS] 才真正清；终态 TTL 是 7 天，一天一次足够。
     */
    suspend fun pruneIfDue(
        nowMs: Long = System.currentTimeMillis(),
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

        /** 单轮重放上限的默认值：**默认只放一条**，其余保持 PENDING（见 `pendingForReplay`）。 */
        const val MAX_REPLAY_PER_RUN = 1

        /** 一轮最多裁决 20 条：裁决要读遥测，条数与取数成本无关，纯粹是为了不长时间占着 Worker。 */
        const val MAX_ADJUDICATE_PER_RUN = 20

        private const val FINISHED_TTL_MS = 7L * 24 * 60 * 60 * 1000

        /** 补发路径的清表间隔；终态 TTL 是 7 天，一天清一次不会积压。 */
        private const val PRUNE_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}
