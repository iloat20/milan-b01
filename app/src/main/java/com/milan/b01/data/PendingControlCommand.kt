package com.milan.b01.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.milan.b01.protocol.CommandKey

/**
 * 指令状态机：只允许 待执行 → 执行中 → 终态，终态不再回到 PENDING。
 *
 * `UNCERTAIN` 是这一版新增的"待裁决态"：进程/系统把 Worker 杀掉时，指令**可能已经发到车上**，
 * 写 `CANCELLED` 等于向用户撒谎（说了"没执行"，实际可能已执行）。它停在 UNCERTAIN，
 * 由下一次车况快照来裁决（见 [com.milan.b01.domain.ControlAdjudication]）。
 *
 * `EXECUTED` 与 `SUCCEEDED` 分开是有意的：前者是"没有回执，但遥测确认了"，后者是"拿到了成功回执"。
 * 两者在界面上一律显示为"已执行"，但在排查"到底有没有下发成功"时是不同的证据。
 *
 * `SENT_UNCONFIRMED` 是"已知发出/受理，但没拿到执行证据"：网关收下了、车辆还没回执，
 * 或服务端压根没返回 msgID。**它不能被当成成功**，界面显示"已发出，待车辆确认"，
 * 由下一次车况快照裁决；它也不进重放集合——可能已经执行，补发就是第二次下发。
 *
 * `UNVERIFIED` 是它的终态之一：鸣笛、解锁充电枪这类没有可对照遥测的指令，
 * 窗口耗尽也证明不了执行，只能诚实地说"无法确认"，而不是判失败。
 *
 * `CANCELLED` 用于会话/车辆切换、旧账号等"确定不该再发"的收口；`EXPIRED` 用于排队超过 TTL 的
 * 行。两者都表示**没有下发**，不能进入待裁决集合，也不能被 Replay 重新捡起。
 */
object ControlQueueStatus {
    const val PENDING = "PENDING"
    const val RUNNING = "RUNNING"
    const val SUCCEEDED = "SUCCEEDED"
    const val EXECUTED = "EXECUTED"
    const val SENT_UNCONFIRMED = "SENT_UNCONFIRMED"
    const val UNCERTAIN = "UNCERTAIN"
    const val FAILED = "FAILED"
    const val UNVERIFIED = "UNVERIFIED"
    const val CANCELLED = "CANCELLED"
    const val EXPIRED = "EXPIRED"

    val TERMINAL = listOf(SUCCEEDED, EXECUTED, FAILED, CANCELLED, UNVERIFIED, EXPIRED)
}

/**
 * `preState` 的证据来源。
 *
 * - [RAW]：来自没有叠加展示 effect 的原始遥测；只有这种值可以参与因果裁决。
 * - [UNKNOWN]：镜像缺失、属于另一台车，或指令本身没有可观测目标状态。
 *
 * 老数据库行没有来源字段，迁移统一标记为 UNKNOWN；不能把老值反推成 RAW。
 */
object ControlPreStateSource {
    const val RAW = "RAW"
    const val UNKNOWN = "UNKNOWN"
}

/**
 * 一条待下发的控车指令。
 *
 * 为什么需要它：系统入口（小组件、磁贴）只把指令丢给 WorkManager 就返回了，
 * 进程可能在 Worker 真正开始前被杀。没有这张表，"用户点了解锁、车没反应"这件事
 * 在本地没有任何痕迹，也没法补发；有了它，回前台/定时任务时能按原 id 重放。
 *
 * `commandType` 存的是指令名（[com.milan.b01.protocol.ControlCommands] 的 label），
 * 不存 cmdid+state：指令表在 :core 里是唯一事实来源，表里再存一份 JSON 只会多一份会过期的真相。
 *
 * `createdAt` 是**入队**时间，`startedAtMs` 是**真正开始下发**的时间（Worker 置 RUNNING 时写）。
 * 裁决窗口必须从后者算：入队后可能被 Doze 压了半小时才执行，用 createdAt 起算会让一条刚被取消
 * 的指令立刻"超时判失败"。
 *
 * `(vehicleId, status, createdAt)` 复合索引服务于全部读路径：按车架号过滤后再按状态/时间
 * 取活动行；单列 `(status, createdAt)` 索引服务不了按车隔离的查询，已由 10→11 迁移替换。
 */
@Entity(
    tableName = "pending_control",
    indices = [Index(value = ["vehicleId", "status", "createdAt"])],
)
data class PendingControlCommand(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val commandType: String,
    val vehicleId: String,
    val createdAt: Long,
    val status: String = ControlQueueStatus.PENDING,
    val retryCount: Int = 0,
    /** 开始下发的时刻；老行（迁移前）为 null，裁决时退回 [createdAt]。 */
    val startedAtMs: Long? = null,
    /** 下发前该指令目标状态：MATCH/MISMATCH/UNKNOWN；用于证明“本指令造成变化”。 */
    val preState: String? = null,
    /**
     * `preState` 的证据来源：[ControlPreStateSource.UNKNOWN] 表示没有可用的原始遥测，
     * [ControlPreStateSource.RAW] 才允许参与 `MISMATCH → 执行` 的因果裁决。
     */
    @ColumnInfo(defaultValue = "'UNKNOWN'")
    val preStateSource: String = ControlPreStateSource.UNKNOWN,
    /**
     * 队列行的硬过期时刻，由入队时的指令类型决定。
     *
     * 这不是 UI 的 2 分钟展示 TTL：它约束数据库里的 PENDING 行，超过后不再允许 claim/发送。
     * 老版本行由 7→8 迁移补上 5 分钟窗口；默认值 0 只用于兼容 SQLite 的 NOT NULL 列。
     */
    @ColumnInfo(defaultValue = "0")
    val expiresAtMs: Long,
)

/**
 * 这一行的指令身份：`commandType` 是 wire 编码，只在这一处解析一次。
 *
 * 为什么是扩展属性而不是 entity 字段：加字段就动 Room schema，得为「升级后队列里
 * 已经躺着的老行」写迁移和回填；回填漏一条，那行就会被 Worker 判成“未知指令”直接失败。
 * 而 [CommandKey.wireLabel] 与 [CommandKey.parse] 已经是可逆编码（有往返测试），
 * 换一个新列只是换编码，换不来任何确定性，只多一次不可逆的数据动作。
 *
 * 扩展属性 Room 完全看不见，schema、既有行、迁移全部零变化。
 */
val PendingControlCommand.key: CommandKey get() = CommandKey.parse(commandType)

private const val UNRESOLVED_ACTIVE =
    "status IN ('UNCERTAIN','SENT_UNCONFIRMED') " +
        "AND COALESCE(startedAtMs, createdAt) >= :unresolvedCutoffMs " +
        "AND COALESCE(startedAtMs, createdAt) <= :nowMs"

private const val PENDING_ACTIVE =
    "status = 'PENDING' AND expiresAtMs > :nowMs AND createdAt <= :nowMs"

private const val ACTIVE_ROW =
    "status = 'RUNNING' OR ($UNRESOLVED_ACTIVE) OR ($PENDING_ACTIVE)"

@Dao
interface PendingControlCommandDao {

    @Insert
    suspend fun insert(command: PendingControlCommand): Long

    /**
     * 状态流转：只允许从 PENDING/RUNNING 迁入。
     *
     * 终态行不能再被迟到的取消/未确认路径改写：一旦 `SUCCEEDED/EXECUTED/FAILED/UNVERIFIED`
     * 已经写入，`markUncertain` 只能返回 0，不能把“执行成功”翻成“结果未知”。
     */
    @Query(
        "UPDATE pending_control SET status = :status WHERE id = :id AND status IN ('PENDING','RUNNING')",
    )
    suspend fun setStatusIfActive(id: Long, status: String): Int

    /**
     * 写终态，但不覆盖已经被别的路径关掉的行。
     *
     * 迟到的 inline/回执收尾如果把 `EXPIRED`（从未下发）翻成 `FAILED`，界面会
     * 报一次"执行失败"，与事实相反；把 `CANCELLED`（登出/换车）翻成执行结果，
     * 更会把上一段会话的动作带进新会话。
     */
    @Query(
        "UPDATE pending_control SET status = :status " +
            "WHERE id = :id AND status NOT IN ('EXPIRED','CANCELLED')",
    )
    suspend fun setStatusUnlessClosed(id: Long, status: String): Int

    /**
     * 只把仍为 PENDING 的行收口。
     *
     * Replay / 重试耗尽路径都是“先查出 PENDING，再决定取消/失败”；中间 Worker 可能已经
     * claim 成 RUNNING 并开始下发。无条件 UPDATE 会把一条可能已发出的指令改成“未下发”，
     * 这里用条件 UPDATE 把决定权留给先 claim 的人。
     */
    @Query(
        "UPDATE pending_control SET status = :status WHERE id = :id AND status = 'PENDING'",
    )
    suspend fun setStatusIfPending(id: Long, status: String): Int

    /**
     * 开始执行：同时记下 `startedAtMs`。
     *
     * `WHERE status = 'PENDING'` 是并发闸门：WorkManager 重投递同一行时，
     * 第二次 `markRunning` 必须返回 0，不能再发一遍。
     */
    @Query(
        "UPDATE pending_control SET status = :status, startedAtMs = :startedAtMs, " +
            "preState = COALESCE(:preState, preState), " +
            "preStateSource = COALESCE(:preStateSource, preStateSource) " +
            "WHERE id = :id AND status = 'PENDING' AND expiresAtMs > :nowMs " +
            // 墙钟回拨后，入队时间会“晚于现在”；这种行不能再被 claim，否则一小时前的
            // 解锁指令会在时钟追回前重新下发。createdAt 正常时恒 <= now。
            "AND createdAt <= :nowMs",
    )
    suspend fun setStarted(
        id: Long,
        status: String,
        startedAtMs: Long,
        preState: String?,
        preStateSource: String?,
        nowMs: Long,
    ): Int

    /**
     * 进程启动时回收上一进程遗留的 RUNNING 行。
     *
     * 新进程启动即证明上一进程的 Worker 已经不存在；这些行既不在重放集合里，也不会再有人
     * 写终态。统一转 UNCERTAIN：不重发（可能已经下发），等下一份车况裁决，避免永久占着
     * activeCount 把后续控车全部挡住。
     *
     * 只恢复 **本进程启动之前** 已经开始的行：Application.onCreate 里这次修复是异步的，
     * WorkManager 完全可能在同一进程里先拉起一个新 Worker 并把它写成 RUNNING；若按
     * “所有 RUNNING”恢复，会把正在执行的这条误标成 UNCERTAIN。
     */
    @Query("UPDATE pending_control SET status = 'UNCERTAIN' WHERE status = 'RUNNING' AND (startedAtMs IS NULL OR startedAtMs < :beforeMs)")
    suspend fun recoverRunningOnProcessStart(beforeMs: Long): Int

    /** 与 [recoverRunningOnProcessStart] 同一筛选条件，供启动恢复同步更新展示镜像。 */
    @Query("SELECT * FROM pending_control WHERE status = 'RUNNING' AND (startedAtMs IS NULL OR startedAtMs < :beforeMs)")
    suspend fun runningStartedBefore(beforeMs: Long): List<PendingControlCommand>

    @Query("SELECT * FROM pending_control WHERE id = :id")
    suspend fun findById(id: Long): PendingControlCommand?

    /** 待裁决的行：按车架号过滤，避免拿 B 车门锁状态给 A 车结案。 */
    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin " +
            "AND status IN ('UNCERTAIN','SENT_UNCONFIRMED') ORDER BY createdAt ASC LIMIT :limit",
    )
    suspend fun awaitingAdjudication(vin: String, limit: Int): List<PendingControlCommand>

    @Query(
        "SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin " +
            "AND status IN ('UNCERTAIN','SENT_UNCONFIRMED')",
    )
    suspend fun awaitingAdjudicationCount(vin: String): Int

    /** 仅 `UNCERTAIN`：老的"进程被杀"路径仍按这个口径统计。 */
    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin AND status = 'UNCERTAIN' " +
            "ORDER BY createdAt ASC LIMIT :limit",
    )
    suspend fun uncertain(vin: String, limit: Int): List<PendingControlCommand>

    @Query("SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin AND status = 'UNCERTAIN'")
    suspend fun uncertainCount(vin: String): Int

    /**
     * 一次发送失败后的重试计数。
     *
     * 只有真正执行过并失败才 +1；Work 被系统延后/未启动不消耗次数。
     * 达到上限时落 FAILED；如果重试时已经超过硬 TTL，落 EXPIRED，不再回到 PENDING。
     */
    @Query(
        "UPDATE pending_control SET retryCount = retryCount + 1, " +
            "status = CASE " +
            "WHEN retryCount + 1 >= :maxRetry THEN 'FAILED' " +
            "WHEN expiresAtMs <= :nowMs THEN 'EXPIRED' " +
            "ELSE 'PENDING' END " +
            "WHERE id = :id AND status IN ('PENDING','RUNNING')",
    )
    suspend fun markRetry(id: Long, maxRetry: Int, nowMs: Long): Int

    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin AND status = 'PENDING' " +
            "AND retryCount >= :maxRetry AND expiresAtMs > :nowMs AND createdAt <= :nowMs " +
            "ORDER BY createdAt ASC",
    )
    suspend fun exhaustedPending(vin: String, maxRetry: Int, nowMs: Long): List<PendingControlCommand>

    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin AND status = 'PENDING' " +
            "AND retryCount < :maxRetry AND expiresAtMs > :nowMs AND createdAt <= :nowMs " +
            "ORDER BY createdAt ASC LIMIT :limit",
    )
    suspend fun pendingForReplay(vin: String, maxRetry: Int, limit: Int, nowMs: Long): List<PendingControlCommand>

    @Query(
        "SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin AND ($ACTIVE_ROW)",
    )
    suspend fun activeCount(vin: String, nowMs: Long, unresolvedCutoffMs: Long): Int

    /**
     * 是否已有更早入队、但仍活动的指令。后入队的 Worker 看到它就必须让路：
     * 非幂等动作不能因为 WorkManager 并行调度而“后发先至”。
     *
     * 已过期的 PENDING 不算活动行：它们不会再下发，不能永久挡住后续指令。
     */
    @Query(
        "SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin AND id != :id " +
            "AND ($ACTIVE_ROW) " +
            "AND (createdAt < :createdAt OR (createdAt = :createdAt AND id < :id))",
    )
    suspend fun earlierActiveCount(
        vin: String,
        id: Long,
        createdAt: Long,
        nowMs: Long,
        unresolvedCutoffMs: Long,
    ): Int

    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin AND status = 'PENDING' " +
            "AND (createdAt > :nowMs OR expiresAtMs <= :nowMs) ORDER BY createdAt ASC",
    )
    suspend fun expiredPending(vin: String, nowMs: Long): List<PendingControlCommand>

    /**
     * 只把仍为 PENDING 的行转 EXPIRED；已被 Worker claim 的 RUNNING 行不能在这里改。
     * `createdAt > :nowMs` 是墙钟回拨的保护：这种行既不可 claim，也不该无限期占表。
     */
    @Query(
        "UPDATE pending_control SET status = 'EXPIRED' WHERE id = :id AND status = 'PENDING' " +
            "AND (createdAt > :nowMs OR expiresAtMs <= :nowMs)",
    )
    suspend fun expireIfPending(id: Long, nowMs: Long): Int

    @Query(
        "SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin " +
            "AND (status = 'RUNNING' OR ($UNRESOLVED_ACTIVE))",
    )
    suspend fun inFlightCount(vin: String, nowMs: Long, unresolvedCutoffMs: Long): Int

    /**
     * 当前最靠前的一条活动行，供“从 DB 反推展示相位”的对账使用。
     *
     * 条件与 [activeCount] 完全一致；`ORDER BY createdAt DESC` 取最新一条：
     * 后入队的指令已经覆盖了前一条的展示语义。
     */
    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin AND ($ACTIVE_ROW) " +
            "ORDER BY createdAt DESC, id DESC LIMIT 1",
    )
    suspend fun activeRow(
        vin: String,
        nowMs: Long,
        unresolvedCutoffMs: Long,
    ): PendingControlCommand?

    @Query("SELECT * FROM pending_control ORDER BY createdAt ASC")
    suspend fun all(): List<PendingControlCommand>

    /**
     * 终态行只留一小段时间用于排查，之后清掉，避免表无限增长。
     *
     * `UNCERTAIN` / `SENT_UNCONFIRMED` 也在清理集合里：它们是"等下一次车况来裁决"的中间态，
     * 正常情况下几分钟内就会被裁决掉；留了 7 天还没人来裁决，说明这台机器再也不会刷新车况了，
     * 留着只会让按钮永远置灰。
     */
    @Query(
        "DELETE FROM pending_control " +
            "WHERE status IN ('SUCCEEDED','EXECUTED','FAILED','CANCELLED','UNVERIFIED','EXPIRED','UNCERTAIN','SENT_UNCONFIRMED') " +
            "AND createdAt < :beforeMs",
    )
    suspend fun deleteFinishedBefore(beforeMs: Long)

    @Query("DELETE FROM pending_control")
    suspend fun clear()
}
