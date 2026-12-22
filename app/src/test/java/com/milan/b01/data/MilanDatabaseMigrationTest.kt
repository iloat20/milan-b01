package com.milan.b01.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 升级路径：老用户手机里是 v2 数据库（只有 `status_samples`），装上新版必须能直接打开。
 *
 * 为什么值得测：`MIGRATION_2_3` 的 SQL 是手写的，与 Room 由实体生成出来的 schema
 * 差一个 NOT NULL 或索引名，Room 就会在**用户设备上**抛
 * `Migration didn't properly handle` ——而这类问题在构建期完全看不出来
 * （`exportSchema = false` 时没有 schema json 可校验，lint 也不查 SQL 内容）。
 *
 * 这里手工造一个 v2 库（结构与 Room v2 生成的一致），再用真实的 `MIGRATIONS` 打开，
 * 迁移后的 schema 会由 Room 自己的 `validateMigration` 校验。
 */
@RunWith(RobolectricTestRunner::class)
class MilanDatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-v2-to-v3.db"

    @After
    fun tearDown() {
        context.deleteDatabase(name)
    }

    @Test
    fun `v2 database opens after migration and both tables work`() = runBlocking {
        createLegacyV2()

        val database = Room.databaseBuilder(context, MilanDatabase::class.java, name)
            .addMigrations(*MilanDatabase.MIGRATIONS)
            .build()
        try {
            // 老数据还在：迁移不是破坏性的。
            assertEquals(1, database.samples().since("VIN-V2", 0L).size)
            // 9→10 删除无写入的 batteryKwh 列与 trip_samples 表；老采样本身必须保留。
            assertTrue(hasColumn(database, "status_samples", "batteryKwh").not())
            assertTrue(hasTable(database, "trip_samples").not())

            // 新表可用：插入一条指令并读回来。
            val id = database.pendingCommands().insert(
                PendingControlCommand(
                    commandType = "上锁",
                    vehicleId = "VIN-V2",
                    createdAt = 1L,
                    status = ControlQueueStatus.PENDING,
                    retryCount = 0,
                    expiresAtMs = ControlCommandTtl.expiresAt("上锁", 1L),
                ),
            )
            assertTrue(id > 0)
            assertEquals(1, database.pendingCommands().pendingForReplay("VIN-V2", 3, 20, nowMs = 1L).size)
        } finally {
            database.close()
        }
    }

    /**
     * v3 → v4：只加一列 `startedAtMs`。
     *
     * 这条迁移的风险点不是"加不上列"，而是**把在途记录丢掉**：v3 的 `pending_control`
     * 里可能正躺着一批 PENDING 指令（用户点了却没执行），重建表的写法会让它们消失。
     * 所以这里断言的正是"老指令还在，且新列可写"。
     */
    @Test
    fun `v3 database gains startedAtMs column and keeps queued rows`() = runBlocking {
        createLegacyV3()

        val database = Room.databaseBuilder(context, MilanDatabase::class.java, V3_NAME)
            .addMigrations(*MilanDatabase.MIGRATIONS)
            .build()
        try {
            val legacyRow = database.pendingCommands().all().single()
            assertEquals("上锁", legacyRow.commandType)
            assertEquals(ControlQueueStatus.PENDING, legacyRow.status)
            // 老行没有开始时刻：裁决时退回 createdAt（见 ControlAdjudication.issuedAtOf）。
            assertNull(legacyRow.startedAtMs)
            // 7→8 给老行补 5 分钟硬 TTL；它可能已经过期，下一次 Replay/Worker 会拒绝发送。
            assertEquals(2000L + ControlCommandTtl.DEFAULT_TTL_MS, legacyRow.expiresAtMs)
            // 8→9 老行没有 preState 来源，只能标 UNKNOWN，不能反推成 RAW。
            assertEquals(ControlPreStateSource.UNKNOWN, legacyRow.preStateSource)

            // 新列真的可写：Worker 开始执行时同时写状态、时间与来源。
            database.pendingCommands().setStarted(
                legacyRow.id,
                ControlQueueStatus.RUNNING,
                4321L,
                preState = "MISMATCH",
                preStateSource = ControlPreStateSource.RAW,
                nowMs = 4321L,
            )
            val updated = database.pendingCommands().all().single()
            assertEquals(ControlQueueStatus.RUNNING, updated.status)
            assertEquals(4321L, updated.startedAtMs)
            assertEquals(ControlPreStateSource.RAW, updated.preStateSource)

            // 4→5 的控车事件账本可用；老指令没有被重建表清掉。
            database.controlEvents().upsert(
                ControlEvent(
                    pendingId = 99L,
                    vehicleId = "VIN-V3",
                    commandType = "开空调",
                    energyKind = ControlEnergyKind.CLIMATE.name,
                    outcome = ControlEventOutcome.CONFIRMED,
                    atMs = 5000L,
                ),
            )
            assertEquals(1, database.controlEvents().since("VIN-V3", 0L).size)
        } finally {
            database.close()
            context.deleteDatabase(V3_NAME)
        }
    }

    /**
     * v10 → v11：`pending_control` 旧的 `(status, createdAt)` 索引换成 `(vehicleId, status, createdAt)`。
     *
     * 只换索引不动数据：老排队指令必须还在；新索引建好、旧索引撤掉，schema 才能与 v11 实体对齐。
     */
    @Test
    fun `v10 database swaps pending_control index for vehicleId composite`() = runBlocking {
        createLegacyV10()

        val database = Room.databaseBuilder(context, MilanDatabase::class.java, V10_NAME)
            .addMigrations(*MilanDatabase.MIGRATIONS)
            .build()
        try {
            assertEquals(1, database.pendingCommands().all().size)
            assertTrue(hasIndex(database, "index_pending_control_vehicleId_status_createdAt"))
            assertTrue(hasIndex(database, "index_pending_control_status_createdAt").not())
        } finally {
            database.close()
            context.deleteDatabase(V10_NAME)
        }
    }

    /** 与 Room v2 生成的 schema 逐字一致（列类型、NOT NULL、索引名）。 */
    private fun createLegacyV2() {
        context.deleteDatabase(name)
        val legacy = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `status_samples` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`vin` TEXT NOT NULL, " +
                "`atMs` INTEGER NOT NULL, " +
                "`soc` REAL NOT NULL, " +
                "`charging` INTEGER NOT NULL, " +
                "`rangeKm` REAL, " +
                "`odometerKm` REAL)",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS index_status_samples_vin_atMs " +
                "ON status_samples (vin, atMs)",
        )
        legacy.execSQL(
            "INSERT INTO status_samples (vin, atMs, soc, charging, rangeKm, odometerKm) " +
                "VALUES ('VIN-V2', 1000, 55.0, 0, NULL, NULL)",
        )
        legacy.version = 2
        legacy.close()
    }

    /** 与 Room v3 生成的 schema 逐字一致：`pending_control` 还没有 `startedAtMs`。 */
    private fun createLegacyV3() {
        context.deleteDatabase(V3_NAME)
        val legacy = context.openOrCreateDatabase(V3_NAME, Context.MODE_PRIVATE, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `status_samples` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`vin` TEXT NOT NULL, " +
                "`atMs` INTEGER NOT NULL, " +
                "`soc` REAL NOT NULL, " +
                "`charging` INTEGER NOT NULL, " +
                "`rangeKm` REAL, " +
                "`odometerKm` REAL)",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS index_status_samples_vin_atMs " +
                "ON status_samples (vin, atMs)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_control` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`commandType` TEXT NOT NULL, " +
                "`vehicleId` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, " +
                "`retryCount` INTEGER NOT NULL)",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS index_pending_control_status_createdAt " +
                "ON pending_control (status, createdAt)",
        )
        // 一条 v3 时代留下的排队指令：迁移后必须还在，否则用户点过的动作就凭空消失了。
        legacy.execSQL(
            "INSERT INTO pending_control (commandType, vehicleId, createdAt, status, retryCount) " +
                "VALUES ('上锁', 'VIN-V3', 2000, 'PENDING', 0)",
        )
        legacy.version = 3
        legacy.close()
    }

    /** 与 Room v10 生成的 schema 逐字一致：三张表、全部列与当时的索引。 */
    private fun createLegacyV10() {
        context.deleteDatabase(V10_NAME)
        val legacy = context.openOrCreateDatabase(V10_NAME, Context.MODE_PRIVATE, null)
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `status_samples` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`vin` TEXT NOT NULL, " +
                "`atMs` INTEGER NOT NULL, " +
                "`soc` REAL NOT NULL, " +
                "`charging` INTEGER NOT NULL, " +
                "`rangeKm` REAL, " +
                "`odometerKm` REAL)",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS index_status_samples_vin_atMs " +
                "ON status_samples (vin, atMs)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_control` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`commandType` TEXT NOT NULL, " +
                "`vehicleId` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, " +
                "`retryCount` INTEGER NOT NULL, " +
                "`startedAtMs` INTEGER, " +
                "`preState` TEXT, " +
                "`preStateSource` TEXT NOT NULL DEFAULT 'UNKNOWN', " +
                "`expiresAtMs` INTEGER NOT NULL DEFAULT 0)",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS index_pending_control_status_createdAt " +
                "ON pending_control (status, createdAt)",
        )
        legacy.execSQL(
            "INSERT INTO pending_control (commandType, vehicleId, createdAt, status, retryCount, expiresAtMs) " +
                "VALUES ('上锁', 'VIN-V10', 2000, 'PENDING', 0, 600000)",
        )
        legacy.execSQL(
            "CREATE TABLE IF NOT EXISTS `control_events` (" +
                "`pendingId` INTEGER PRIMARY KEY NOT NULL, " +
                "`vehicleId` TEXT NOT NULL, " +
                "`commandType` TEXT NOT NULL, " +
                "`energyKind` TEXT NOT NULL, " +
                "`outcome` TEXT NOT NULL, " +
                "`atMs` INTEGER NOT NULL)",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS index_control_events_vehicleId_atMs " +
                "ON control_events (vehicleId, atMs)",
        )
        legacy.execSQL(
            "CREATE INDEX IF NOT EXISTS index_control_events_energyKind_atMs " +
                "ON control_events (energyKind, atMs)",
        )
        legacy.version = 10
        legacy.close()
    }

    private fun hasColumn(database: MilanDatabase, table: String, column: String): Boolean {
        database.openHelper.readableDatabase.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex) == column) return true
            }
        }
        return false
    }

    private fun hasTable(database: MilanDatabase, table: String): Boolean {
        database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table),
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun hasIndex(database: MilanDatabase, name: String): Boolean {
        database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND name = ?",
            arrayOf(name),
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private companion object {
        const val V3_NAME = "migration-v3-to-v4.db"
        const val V10_NAME = "migration-v10-to-v11.db"
    }
}
