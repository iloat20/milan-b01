package com.milan.b01.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 车况采样点：充电曲线与里程统计都从这里重建。
 *
 * `(vin, atMs)` 复合索引：所有查询都是「某车 + 时间窗」，没有索引时会全表扫 + 排序。
 * 采样按 5 分钟一条算，90 天约 2.6 万行，索引后窗口查询直接走区间扫描。
 *
 * 实现 :core 的 [SampleView]：统计逻辑只认那 5 个字段，不需要为了聚合把实体复制一份，
 * 数据页热路径上也就没有额外的对象分配。
 */
@Entity(
    tableName = "status_samples",
    indices = [Index(value = ["vin", "atMs"])],
)
data class StatusSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    override val vin: String,
    override val atMs: Long,
    override val soc: Double,
    override val charging: Boolean,
    override val rangeKm: Double?,
    override val odometerKm: Double?,
    /** 写入这条采样时的电池容量；旧行为 null，用于避免改设置后追溯改写历史能量。 */
    override val batteryKwh: Double? = null,
) : SampleView

@Dao
interface StatusSampleDao {

    @Insert
    suspend fun insert(sample: StatusSample)

    @Query("SELECT * FROM status_samples WHERE vin = :vin ORDER BY atMs DESC LIMIT 1")
    suspend fun latest(vin: String): StatusSample?

    @Query("SELECT * FROM status_samples WHERE vin = :vin AND atMs >= :sinceMs ORDER BY atMs ASC")
    suspend fun since(vin: String, sinceMs: Long): List<StatusSample>

    @Query("DELETE FROM status_samples WHERE atMs < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)

    @Query("DELETE FROM status_samples")
    suspend fun clear()
}

/**
 * 行程采样点：比 [StatusSample] 更密（行驶 30 秒一条），只保留电压/电流/车速/经纬度这些
 * “重建行程需要、但充电统计不需要”的事实。
 *
 * 单独一张表的原因：`status_samples` 的写入节流是 5 分钟/30 分钟，用它算最高车速和
 * 电压×电流积分会严重失真；把行程采样塞进去又会让 90 天的充电曲线膨胀数倍。
 */
@Entity(
    tableName = "trip_samples",
    indices = [Index(value = ["vin", "atMs"])],
)
data class TripSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vin: String,
    val atMs: Long,
    val speedKmh: Double? = null,
    val soc: Double? = null,
    val rangeKm: Double? = null,
    val odometerKm: Double? = null,
    val packVoltageV: Double? = null,
    val packCurrentA: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val charging: Boolean,
    val gear: String? = null,
)

@Dao
interface TripSampleDao {

    @Insert
    suspend fun insert(sample: TripSampleEntity)

    @Query("SELECT * FROM trip_samples WHERE vin = :vin ORDER BY atMs DESC LIMIT 1")
    suspend fun latest(vin: String): TripSampleEntity?

    @Query("SELECT * FROM trip_samples WHERE vin = :vin AND atMs >= :sinceMs ORDER BY atMs ASC")
    suspend fun since(vin: String, sinceMs: Long): List<TripSampleEntity>

    @Query("DELETE FROM trip_samples WHERE atMs < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)

    @Query("DELETE FROM trip_samples")
    suspend fun clear()
}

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
 * `CANCELLED` 保留但不再写入：老版本留下的行还在表里，枚举值不能删。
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

    val TERMINAL = listOf(SUCCEEDED, EXECUTED, FAILED, CANCELLED, UNVERIFIED)

    /** 还没有结论的行（界面据此判断"有指令在途/待裁决"）。 */
    val ACTIVE = listOf(PENDING, RUNNING, UNCERTAIN, SENT_UNCONFIRMED)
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
 * `(status, createdAt)` 索引服务于唯一的读路径——"取所有 PENDING 按时间升序"。
 */
@Entity(
    tableName = "pending_control",
    indices = [Index(value = ["status", "createdAt"])],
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
)

@Dao
interface PendingControlCommandDao {

    @Insert
    suspend fun insert(command: PendingControlCommand): Long

    /** 状态流转：Worker 真正开始执行时 RUNNING，结束时写终态。 */
    @Query("UPDATE pending_control SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String)

    /**
     * 开始执行：同时记下 `startedAtMs`。
     *
     * `WHERE status = 'PENDING'` 是并发闸门：WorkManager 重投递同一行时，
     * 第二次 `markRunning` 必须返回 0，不能再发一遍。
     */
    @Query(
        "UPDATE pending_control SET status = :status, startedAtMs = :startedAtMs, " +
            "preState = COALESCE(:preState, preState) WHERE id = :id AND status = 'PENDING'",
    )
    suspend fun setStarted(id: Long, status: String, startedAtMs: Long, preState: String?): Int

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
     * 达到上限时直接落 FAILED，避免 PENDING 永久卡在表里。
     */
    @Query(
        "UPDATE pending_control SET retryCount = retryCount + 1, " +
            "status = CASE WHEN retryCount + 1 >= :maxRetry THEN 'FAILED' ELSE 'PENDING' END " +
            "WHERE id = :id AND status IN ('PENDING','RUNNING')",
    )
    suspend fun markRetry(id: Long, maxRetry: Int): Int

    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin AND status = 'PENDING' " +
            "AND retryCount >= :maxRetry ORDER BY createdAt ASC",
    )
    suspend fun exhaustedPending(vin: String, maxRetry: Int): List<PendingControlCommand>

    @Query(
        "SELECT * FROM pending_control WHERE vehicleId = :vin AND status = 'PENDING' " +
            "AND retryCount < :maxRetry ORDER BY createdAt ASC LIMIT :limit",
    )
    suspend fun pendingForReplay(vin: String, maxRetry: Int, limit: Int): List<PendingControlCommand>

    @Query(
        "SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin " +
            "AND status IN ('PENDING','RUNNING','UNCERTAIN','SENT_UNCONFIRMED')",
    )
    suspend fun activeCount(vin: String): Int

    /**
     * 是否已有更早入队、但仍活动的指令。后入队的 Worker 看到它就必须让路：
     * 非幂等动作不能因为 WorkManager 并行调度而“后发先至”。
     */
    @Query(
        "SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin AND id != :id " +
            "AND status IN ('PENDING','RUNNING','UNCERTAIN','SENT_UNCONFIRMED') " +
            "AND (createdAt < :createdAt OR (createdAt = :createdAt AND id < :id))",
    )
    suspend fun earlierActiveCount(vin: String, id: Long, createdAt: Long): Int

    @Query(
        "SELECT COUNT(*) FROM pending_control WHERE vehicleId = :vin " +
            "AND status IN ('RUNNING','UNCERTAIN','SENT_UNCONFIRMED')",
    )
    suspend fun inFlightCount(vin: String): Int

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
            "WHERE status IN ('SUCCEEDED','EXECUTED','FAILED','CANCELLED','UNVERIFIED','UNCERTAIN','SENT_UNCONFIRMED') " +
            "AND createdAt < :beforeMs",
    )
    suspend fun deleteFinishedBefore(beforeMs: Long)

    @Query("DELETE FROM pending_control")
    suspend fun clear()
}

/**
 * 控车事件账本。
 *
 * 与 [PendingControlCommand] 分开的原因：队列的终态只保留 7 天（为了不让按钮永久置灰），
 * 而能耗统计要回看 30 天以上。把审计证据绑在队列的生命周期上，就会出现
 * "能耗页问 30 天，指令记录只剩 7 天"的静默缺口。
 *
 * `pendingId` 是主键而不是自增 id：同一条指令从"未确认"到"遥测确认"必须覆盖同一行，
 * 否则一次操作会被记成两次，能耗页的次数就虚高。
 */
@Entity(
    tableName = "control_events",
    indices = [
        Index(value = ["vehicleId", "atMs"]),
        Index(value = ["energyKind", "atMs"]),
    ],
)
data class ControlEvent(
    @PrimaryKey val pendingId: Long,
    val vehicleId: String,
    val commandType: String,
    val energyKind: String,
    val outcome: String,
    val atMs: Long,
)

@Dao
interface ControlEventDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: ControlEvent)

    @Query("SELECT * FROM control_events WHERE vehicleId = :vin AND atMs >= :sinceMs ORDER BY atMs DESC")
    suspend fun since(vin: String, sinceMs: Long): List<ControlEvent>

    @Query("DELETE FROM control_events WHERE atMs < :beforeMs")
    suspend fun deleteBefore(beforeMs: Long)

    @Query("DELETE FROM control_events")
    suspend fun clear()
}

@Database(
    entities = [StatusSample::class, PendingControlCommand::class, ControlEvent::class, TripSampleEntity::class],
    version = 7,
    exportSchema = true,
)

abstract class MilanDatabase : RoomDatabase() {

    abstract fun samples(): StatusSampleDao

    abstract fun tripSamples(): TripSampleDao

    abstract fun pendingCommands(): PendingControlCommandDao

    abstract fun controlEvents(): ControlEventDao

    companion object {
        @Volatile
        private var instance: MilanDatabase? = null

        /** 新增 (vin, atMs) 索引；不丢历史数据（不用破坏性迁移）。 */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_status_samples_vin_atMs " +
                        "ON status_samples (vin, atMs)",
                )
            }
        }

        /**
         * 2 → 3：新增待下发指令表。
         *
         * 这条 SQL 必须与 [PendingControlCommand] 生成的 schema 逐字对应（列顺序、NOT NULL、
         * 索引名），否则 Room 打开数据库时会报 `Migration didn't properly handle`。
         * 老用户升级不能走破坏性迁移：`status_samples` 是 90 天的充电历史，删了就没有了。
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_control` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`commandType` TEXT NOT NULL, " +
                        "`vehicleId` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`retryCount` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_pending_control_status_createdAt " +
                        "ON `pending_control` (`status`, `createdAt`)",
                )
            }
        }

        /**
         * 3 → 4：给指令表加"开始下发时刻"。
         *
         * 用 `ADD COLUMN` 而不是重建表：老行的 `startedAtMs` 为 NULL，裁决时退回 `createdAt`，
         * 不会因为迁移丢掉还有意义的在途记录。列必须是 NULL 允许的（Room 对 `Long?` 生成不带 NOT NULL）。
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending_control` ADD COLUMN `startedAtMs` INTEGER")
            }
        }

        /**
         * 4 → 5：新增控车事件账本。
         *
         * 只 CREATE，不动老表：`status_samples` 与 `pending_control` 都必须原样保留。
         * SQL 必须与 [ControlEvent] 生成的 schema 逐字对应，否则 Room 会在用户设备上
         * 抛 `Migration didn't properly handle`。
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `control_events` (" +
                        "`pendingId` INTEGER PRIMARY KEY NOT NULL, " +
                        "`vehicleId` TEXT NOT NULL, " +
                        "`commandType` TEXT NOT NULL, " +
                        "`energyKind` TEXT NOT NULL, " +
                        "`outcome` TEXT NOT NULL, " +
                        "`atMs` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_control_events_vehicleId_atMs " +
                        "ON `control_events` (`vehicleId`, `atMs`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_control_events_energyKind_atMs " +
                        "ON `control_events` (`energyKind`, `atMs`)",
                )
            }
        }

        /**
         * 5 → 6：控车行增加“下发前状态”，采样增加“记录时电池容量”。
         *
         * 两列都可为 NULL：老行没有证据/没有容量时，裁决保守落 UNVERIFIED，
         * 统计回退到当前设置，而不是把它当成“已确认执行”或改写旧记录。
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending_control` ADD COLUMN `preState` TEXT")
                db.execSQL("ALTER TABLE `status_samples` ADD COLUMN `batteryKwh` REAL")
            }
        }

        /**
         * 6 → 7：新增行程采样表。
         *
         * 只 CREATE，不动 `status_samples` / `pending_control` / `control_events`：
         * 老用户的充电与控车历史必须原样保留。SQL 与 [TripSampleEntity] 生成 schema
         * 逐字对应（列顺序、NOT NULL、索引名），否则 Room 会抛
         * `Migration didn't properly handle`。
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `trip_samples` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`vin` TEXT NOT NULL, " +
                        "`atMs` INTEGER NOT NULL, " +
                        "`speedKmh` REAL, " +
                        "`soc` REAL, " +
                        "`rangeKm` REAL, " +
                        "`odometerKm` REAL, " +
                        "`packVoltageV` REAL, " +
                        "`packCurrentA` REAL, " +
                        "`latitude` REAL, " +
                        "`longitude` REAL, " +
                        "`charging` INTEGER NOT NULL, " +
                        "`gear` TEXT)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_trip_samples_vin_atMs " +
                        "ON `trip_samples` (`vin`, `atMs`)",
                )
            }
        }

        /**
         * 全部迁移。抽成数组是为了让单测能用**真的** v2/v3 数据库文件验证升级路径：
         * 迁移一旦与实体定义对不上，Room 打开数据库时会直接抛
         * `Migration didn't properly handle`，而不是等用户升级后崩在启动。
         */
        internal val MIGRATIONS: Array<Migration> =
            arrayOf(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
            )

        fun get(context: Context): MilanDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MilanDatabase::class.java,
                    "milan_history.db",
                ).addMigrations(*MIGRATIONS)
                    .build().also { instance = it }
            }
    }
}
