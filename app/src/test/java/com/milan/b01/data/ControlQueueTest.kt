package com.milan.b01.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.protocol.ControlCommands
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 队列状态机：这套断言就是"补发"功能的安全边界。
 *
 * 用真的 SQLite（in-memory Room）而不是 mock DAO：这里要验证的正是
 * "SQL 条件写对了没有"——`WHERE status = 'PENDING' AND retryCount < 3 ORDER BY createdAt`，
 * 用 mock 断言等于自己验证自己。
 */
@RunWith(RobolectricTestRunner::class)
class ControlQueueTest {

    private lateinit var database: MilanDatabase
    private lateinit var queue: ControlQueue

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queue = ControlQueue(context, database)
        // 行 id 在每个 in-memory 库里从头开始；会话账本在 SharedPreferences 里是持久的，
        // 不清会让上一个用例的 pending_1 账本串到这一个用例。
        runBlocking { queue.clear() }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `enqueue writes a pending row with zero retries`() = runBlocking {
        val id = queue.enqueue(LOCK, vehicleId = VIN, nowMs = 100L)
        val row = queue.all().single()

        assertTrue("id 必须是自增后的真实主键", id > 0)
        assertEquals(ControlQueueStatus.PENDING, row.status)
        assertEquals("上锁", row.commandType)
        assertEquals(VIN, row.vehicleId)
        assertEquals(100L, row.createdAt)
        assertEquals(0, row.retryCount)
    }

    @Test
    fun `session epoch is remembered at enqueue and dropped at terminal`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 10L, sessionEpoch = 42L)
        assertEquals(42L, queue.sessionEpoch(id))

        queue.markFinished(id, ControlQueueStatus.FAILED)
        assertNull("终态行不再需要会话归属", queue.sessionEpoch(id))

        val next = queue.enqueue(AC_ON, VIN, nowMs = 20L, sessionEpoch = 43L)
        queue.clear()
        assertNull("登出清库必须同时清掉会话账本", queue.sessionEpoch(next))
    }

    @Test
    fun `replay set is ordered by creation time and skips running rows`() = runBlocking {
        val second = queue.enqueue(AC_ON, VIN, nowMs = 200L)
        val first = queue.enqueue(LOCK, VIN, nowMs = 100L)

        // 先入队的行被 Worker 抢到：它已开始执行，绝不能再被补发。
        queue.markRunning(first)

        val rows = queue.pendingForReplay(VIN)
        assertEquals(1, rows.size)
        assertEquals(second, rows.single().id)
    }

    @Test
    fun `rows that used all retries become failed and drop out of replay`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        repeat(ControlQueue.MAX_RETRY) { queue.markRetry(id) }

        val row = queue.all().single()
        assertEquals(ControlQueue.MAX_RETRY, row.retryCount)
        assertEquals(ControlQueueStatus.FAILED, row.status)
        assertTrue("重试到上限后不再补发", queue.pendingForReplay(VIN).isEmpty())
    }

    @Test
    fun `close exhausted is scoped to vin and session epoch`() = runBlocking {
        val current = queue.enqueue(LOCK, VIN, nowMs = 1L, sessionEpoch = 42L)
        val old = queue.enqueue(AC_ON, VIN, nowMs = 2L, sessionEpoch = 41L)
        val otherVin = queue.enqueue(LOCK, OTHER_VIN, nowMs = 3L, sessionEpoch = 42L)

        // 正常 markRetry 到上限会直接落 FAILED；这里手工造出旧版本可能留下的
        // “retryCount 已耗尽但仍是 PENDING”行。
        database.openHelper.writableDatabase.execSQL(
            "UPDATE pending_control SET retryCount = ? WHERE id IN (?, ?, ?)",
            arrayOf<Any>(ControlQueue.MAX_RETRY, current, old, otherVin),
        )

        val failedCurrent = queue.closeExhausted(VIN, expectedEpoch = 42L)

        assertEquals(1, failedCurrent)
        val rows = queue.all().associateBy { it.id }
        assertEquals(ControlQueueStatus.FAILED, rows.getValue(current).status)
        assertEquals("旧会话行只取消，不写失败", ControlQueueStatus.CANCELLED, rows.getValue(old).status)
        assertEquals("别的 VIN 不该被全局 UPDATE 波及", ControlQueueStatus.PENDING, rows.getValue(otherVin).status)
        assertNull(queue.sessionEpoch(current))
        assertNull(queue.sessionEpoch(old))
        assertEquals(42L, queue.sessionEpoch(otherVin))
    }

    @Test
    fun `markRetry increments the counter and keeps the row pending until exhausted`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        queue.markRetry(id)
        queue.markRetry(id)

        val row = queue.all().single()
        assertEquals(2, row.retryCount)
        // 未到上限：仍是 PENDING，Worker 若又被系统杀掉，下一轮还能捡起来。
        assertEquals(ControlQueueStatus.PENDING, row.status)
        assertEquals(1, queue.pendingForReplay(VIN).size)
    }

    @Test
    fun `process start turns orphan running rows into uncertain`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 100L)
        queue.markRunning(id, nowMs = 200L)
        assertEquals(ControlQueueStatus.RUNNING, queue.all().single().status)

        val recovered = queue.recoverRunningOnProcessStart()

        assertEquals(1, recovered)
        assertEquals(ControlQueueStatus.UNCERTAIN, queue.all().single().status)
        // 不能回 PENDING：可能已经下发，重放会变成第二次控车。
        assertTrue(queue.pendingForReplay(VIN).isEmpty())
    }

    @Test
    fun `process start recovery leaves a worker started after the cutoff alone`() = runBlocking {
        // Application.onCreate 的恢复是异步的；同一进程随后拉起的 Worker 可能已经
        // 把行标成 RUNNING。恢复只能用进程启动前的 startedAtMs，不能误伤正在执行的这条。
        val id = queue.enqueue(LOCK, VIN, nowMs = 100L)
        queue.markRunning(id, nowMs = 300L)

        val recovered = queue.recoverRunningOnProcessStart(beforeMs = 200L)

        assertEquals(0, recovered)
        assertEquals(ControlQueueStatus.RUNNING, queue.all().single().status)
    }

    @Test
    fun `terminal rows leave the active set immediately`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        queue.markRunning(id)
        assertEquals(1, queue.activeCount(VIN))

        queue.markFinished(id, ControlQueueStatus.SUCCEEDED)
        assertEquals(0, queue.activeCount(VIN))
        assertTrue(queue.pendingForReplay(VIN).isEmpty())
    }

    @Test
    fun `prune drops only old terminal rows`() = runBlocking {
        val nowMs = 10_000L
        val old = nowMs - 8L * 24 * 60 * 60 * 1000
        queue.enqueue(LOCK, VIN, nowMs = old).also { queue.markFinished(it, ControlQueueStatus.FAILED) }
        queue.enqueue(AC_ON, VIN, nowMs = old)

        queue.prune(nowMs)

        // 过期终态被清掉，但同年代的 PENDING 必须留着——它还没执行过。
        assertEquals(1, queue.all().size)
        assertEquals("开空调", queue.all().single().commandType)
    }

    @Test
    fun `pruneIfDue skips repeated resumes inside the interval`() = runBlocking {
        val nowMs = 10L * 24 * 60 * 60 * 1000
        val old = nowMs - 8L * 24 * 60 * 60 * 1000

        queue.enqueue(LOCK, VIN, nowMs = old).also { queue.markFinished(it, ControlQueueStatus.FAILED) }
        queue.pruneIfDue(nowMs)
        assertTrue("第一次调用应清掉过期终态", queue.all().isEmpty())

        queue.enqueue(AC_ON, VIN, nowMs = old).also { queue.markFinished(it, ControlQueueStatus.FAILED) }
        queue.pruneIfDue(nowMs + 60L * 60 * 1000)
        assertEquals("一小时后仍不到下次清理窗口", 1, queue.all().size)

        queue.pruneIfDue(nowMs + 25L * 60 * 60 * 1000)
        assertTrue("超过一天后应再次清理", queue.all().isEmpty())
    }

    @Test
    fun `per-run limit caps how many commands are replayed at once`() = runBlocking {
        repeat(3) { index -> queue.enqueue(LOCK, VIN, nowMs = index.toLong()) }

        assertEquals(2, queue.pendingForReplay(vin = VIN, limit = 2).size)
    }

    @Test
    fun `later row yields to an earlier active row`() = runBlocking {
        val first = queue.enqueue(LOCK, VIN, nowMs = 1L)
        val second = queue.enqueue(AC_ON, VIN, nowMs = 2L)

        assertEquals(0, queue.earlierActiveCount(VIN, first, 1L))
        assertEquals(1, queue.earlierActiveCount(VIN, second, 2L))
    }

    @Test
    fun `markRunning only succeeds once per row`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        assertTrue(queue.markRunning(id))
        // 同一行被两个 Worker 拉起时，第二次必须失败，不能再发一遍。
        assertFalse(queue.markRunning(id))
        assertEquals(ControlQueueStatus.RUNNING, queue.all().single().status)
    }

    @Test
    fun `clear empties the queue`() = runBlocking {
        queue.enqueue(LOCK, VIN, nowMs = 1L)
        queue.enqueue(AC_ON, VIN, nowMs = 2L)
        queue.clear()

        assertTrue(queue.all().isEmpty())
    }

    @Test
    fun `cancelling parks the row as uncertain with the start time`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 100L)
        queue.markRunning(id, nowMs = 150L)
        queue.markUncertain(id)

        val row = queue.all().single()
        assertEquals(ControlQueueStatus.UNCERTAIN, row.status)
        // 裁决窗口要从"开始下发"算，不能用入队时间。
        assertEquals(150L, row.startedAtMs)
        // 待裁决的行不能进重放集合：它可能已经下发过，补发就是二次下发。
        assertTrue(queue.pendingForReplay(VIN).isEmpty())
        assertEquals(1, queue.uncertainCount(VIN))
        assertEquals(1, queue.activeCount(VIN))
    }

    @Test
    fun `adjudicated rows leave the active set`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        queue.markRunning(id, nowMs = 2L)
        queue.markUncertain(id)
        assertEquals(1, queue.uncertainCount(VIN))

        // 遥测确认执行过：EXECUTED 是终态，但仍保留 traces 直到 prune。
        queue.markFinished(id, ControlQueueStatus.EXECUTED)
        assertEquals(0, queue.uncertainCount(VIN))
        assertEquals(0, queue.activeCount(VIN))
    }

    @Test
    fun `prune also drops stale uncertain rows`() = runBlocking {
        val nowMs = 10_000L
        val old = nowMs - 8L * 24 * 60 * 60 * 1000
        val id = queue.enqueue(LOCK, VIN, nowMs = old)
        queue.markRunning(id, nowMs = old)
        queue.markUncertain(id)

        queue.prune(nowMs)

        // 7 天没人来裁决，说明这台机器再也不会刷新车况了：留着只会永久置灰按钮。
        assertTrue(queue.all().isEmpty())
    }

    @Test
    fun `sent unconfirmed stays active but out of the replay set`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 100L)
        queue.markRunning(id, nowMs = 150L)
        queue.markSentUnconfirmed(id)

        val row = queue.all().single()
        assertEquals(ControlQueueStatus.SENT_UNCONFIRMED, row.status)
        // 裁决窗口仍从真正开始下发算。
        assertEquals(150L, row.startedAtMs)
        // 可能已经执行过：补发就是第二次下发。
        assertTrue(queue.pendingForReplay(VIN).isEmpty())
        assertEquals(1, queue.activeCount(VIN))
        assertEquals(0, queue.uncertainCount(VIN))
        assertEquals(1, queue.awaitingAdjudicationCount(VIN))
    }

    @Test
    fun `awaiting adjudication covers both uncertain and sent rows`() = runBlocking {
        val uncertainId = queue.enqueue(LOCK, VIN, nowMs = 100L)
        queue.markRunning(uncertainId, nowMs = 110L)
        queue.markUncertain(uncertainId)

        val sentId = queue.enqueue(AC_ON, VIN, nowMs = 200L)
        queue.markRunning(sentId, nowMs = 210L)
        queue.markSentUnconfirmed(sentId)

        val rows = queue.awaitingAdjudication(VIN)
        assertEquals(2, rows.size)
        // 按入队顺序裁决，先发生的事先结案。
        assertEquals(listOf(uncertainId, sentId), rows.map { it.id })
        assertEquals(2, queue.awaitingAdjudicationCount(VIN))
    }

    @Test
    fun `prune drops stale sent unconfirmed rows`() = runBlocking {
        val nowMs = 10_000L
        val old = nowMs - 8L * 24 * 60 * 60 * 1000
        val id = queue.enqueue(LOCK, VIN, nowMs = old)
        queue.markRunning(id, nowMs = old)
        queue.markSentUnconfirmed(id)

        queue.prune(nowMs)

        // 7 天等不到遥测裁决：和 UNCERTAIN 一样清掉，否则按钮会永久置灰。
        assertTrue(queue.all().isEmpty())
    }

    private companion object {
        const val VIN = "LPAB1234567890626"
        const val OTHER_VIN = "LPAB1234567890627"

        val LOCK = ControlCommands.byLabel("上锁")!!
        val AC_ON = ControlCommands.byLabel("开空调")!!
    }
}

