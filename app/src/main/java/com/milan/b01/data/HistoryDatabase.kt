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
    entities = [StatusSample::class, PendingControlCommand::class, ControlEvent::class],
    version = 11,
    exportSchema = true,
)
abstract class MilanDatabase : RoomDatabase() {

    abstract fun samples(): StatusSampleDao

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
         * 6 → 7：新增行程采样表（历史迁移）。
         *
         * 这张表在 9→10 已被删除；保留这条迁移只为让 v6 老库能沿完整链升级到 v10。
         * 只 CREATE，不动 `status_samples` / `pending_control` / `control_events`：
         * 老用户的充电与控车历史必须原样保留。SQL 必须与当时的实体 schema 逐字对应
         * （列顺序、NOT NULL、索引名），否则 Room 会抛 `Migration didn't properly handle`。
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
         * 7 → 8：给指令表加硬过期时刻。
         *
         * 老行没有 TTL，升级时统一补 5 分钟窗口：已经躺了很久的 PENDING 会在下一次
         * Replay/Worker 检查时转 EXPIRED，而不是继续被补发。`@ColumnInfo(defaultValue = "0")`
         * 与这里的 `DEFAULT 0` 对齐，避免 Room 在打开数据库时因 schema 默认值不一致报错。
         */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `pending_control` ADD COLUMN `expiresAtMs` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "UPDATE `pending_control` SET `expiresAtMs` = `createdAt` + " +
                        "${ControlCommandTtl.DEFAULT_TTL_MS} WHERE `expiresAtMs` = 0",
                )
            }
        }

        /**
         * 8 → 9：给 `preState` 增加证据来源。
         *
         * 老行只有 `preState`，没有来源信息：统一标 UNKNOWN，绝不把无法证明来源的旧值
         * 反推成 RAW。已有具体值的行也不回填 RAW，因为无法确认当时读的是不是被 effect
         * 污染过的展示快照；只有新版本从 [com.milan.b01.data.StatusSnapshotStore.peekObserved]
         * 写出的行才带 RAW。
         */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `pending_control` ADD COLUMN `preStateSource` TEXT NOT NULL DEFAULT 'UNKNOWN'",
                )
            }
        }

        /**
         * 9 → 10：删除两个“有 schema、无生产写入/读取”的字段与表。
         *
         * `status_samples.batteryKwh` 从 0.3.66 起就不再写入，统计也不使用；保留它只会让
         * 后续误以为“历史能量可按记录容量追溯”。`trip_samples` 从未有生产写入，却保存了
         * 经纬度列。两者都没有读取方，因此这里重建采样表并删除行程表；充电采样本身
         * 原样保留，不能走破坏性迁移。
         */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `status_samples_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`vin` TEXT NOT NULL, " +
                        "`atMs` INTEGER NOT NULL, " +
                        "`soc` REAL NOT NULL, " +
                        "`charging` INTEGER NOT NULL, " +
                        "`rangeKm` REAL, " +
                        "`odometerKm` REAL)",
                )
                db.execSQL(
                    "INSERT INTO `status_samples_new` " +
                        "(`id`, `vin`, `atMs`, `soc`, `charging`, `rangeKm`, `odometerKm`) " +
                        "SELECT `id`, `vin`, `atMs`, `soc`, `charging`, `rangeKm`, `odometerKm` " +
                        "FROM `status_samples`",
                )
                db.execSQL("DROP TABLE `status_samples`")
                db.execSQL("ALTER TABLE `status_samples_new` RENAME TO `status_samples`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_status_samples_vin_atMs " +
                        "ON `status_samples` (`vin`, `atMs`)",
                )
                db.execSQL("DROP TABLE IF EXISTS `trip_samples`")
            }
        }

        /**
         * 10 → 11：`pending_control` 索引换成 `(vehicleId, status, createdAt)` 复合索引。
         *
         * 既有读路径全部先按车架号过滤（待裁决/重放/活动计数），旧的 `(status, createdAt)`
         * 单列前缀索引走不了按车隔离的查询；这里 DROP 旧索引、CREATE 新索引，不动任何数据行。
         */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_pending_control_status_createdAt`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_control_vehicleId_status_createdAt` " +
                        "ON `pending_control` (`vehicleId`, `status`, `createdAt`)",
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
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
            )

        fun get(context: Context): MilanDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                MilanDatabase::class.java,
                "milan_history.db",
            ).addMigrations(*MIGRATIONS)
                .build().also { instance = it }
        }
    }
}
