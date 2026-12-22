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
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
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
        // 没有 preState 就没有因果证据来源，不能默认标成 RAW。
        assertEquals(ControlPreStateSource.UNKNOWN, row.preStateSource)
        assertNull(row.preState)
    }

    @Test
    fun `enqueue persists session epoch before returning`() = runBlocking {
        val id = queue.enqueue(LOCK, vehicleId = VIN, nowMs = 100L, sessionEpoch = 42L)

        // 账本必须已经同步落到 SharedPreferences；新实例（模拟 Worker 另一进程）
        // 也要能读到，否则 Worker 会按“无会话归属”取消这条合法指令。
        assertEquals(42L, ControlQueueSessionLedger(context).epochOf(id))
    }

    @Test
    fun `markRetry on a cancelled row says stop instead of retrying`() = runBlocking {
        val id = queue.enqueue(LOCK, vehicleId = VIN, nowMs = 100L, sessionEpoch = 1L)
        queue.markFinished(id, ControlQueueStatus.CANCELLED)

        // DAO 的条件 UPDATE 影响 0 行：这轮 Work 没有可推进的对象，调用方必须显式结束。
        assertTrue(queue.markRetry(id, nowMs = 200L))
    }

    @Test
    fun `late terminal write cannot rewrite an expired or cancelled row`() = runBlocking {
        val expired = queue.enqueue(LOCK, vehicleId = VIN, nowMs = 100L, sessionEpoch = 1L)
        assertTrue(queue.markFinished(expired, ControlQueueStatus.EXPIRED))
        assertFalse(
            "终态行已经写过，迟到路径必须知道这次 UPDATE 落空",
            queue.markFinished(expired, ControlQueueStatus.FAILED),
        )
        assertEquals(ControlQueueStatus.EXPIRED, queue.find(expired)?.status)

        val cancelled = queue.enqueue(LOCK, vehicleId = VIN, nowMs = 200L, sessionEpoch = 1L)
        assertTrue(queue.markFinished(cancelled, ControlQueueStatus.CANCELLED))
        assertFalse(queue.markFinished(cancelled, ControlQueueStatus.SUCCEEDED))
        assertEquals(ControlQueueStatus.CANCELLED, queue.find(cancelled)?.status)
    }

    @Test
    fun `finishIfPending refuses a row a worker already claimed`() = runBlocking {
        val id = queue.enqueue(LOCK, vehicleId = VIN, nowMs = 100L, sessionEpoch = 1L)
        assertTrue(queue.markRunning(id, nowMs = 110L))

        // Replay 查出来时是 PENDING，但 Worker 已经 claim：不能再把它改成“未下发”。
        assertFalse(queue.finishIfPending(id, ControlQueueStatus.CANCELLED))
        assertFalse(queue.finishIfPending(id, ControlQueueStatus.FAILED))
        assertEquals(ControlQueueStatus.RUNNING, queue.find(id)?.status)
    }

    @Test
    fun `enqueue persists RAW source only for concrete observed prestate`() = runBlocking {
        queue.enqueue(LOCK, VIN, nowMs = 100L, preState = "MISMATCH")
        queue.enqueue(AC_ON, VIN, nowMs = 200L, preState = "UNKNOWN")

        val rows = queue.all().sortedBy { it.createdAt }
        assertEquals(ControlPreStateSource.RAW, rows[0].preStateSource)
        assertEquals(ControlPreStateSource.UNKNOWN, rows[1].preStateSource)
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
        queue.markRunning(first, nowMs = CLOCK)

        val rows = queue.pendingForReplay(VIN, nowMs = CLOCK)
        assertEquals(1, rows.size)
        assertEquals(second, rows.single().id)
    }

    @Test
    fun `rows that used all retries become failed and drop out of replay`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        repeat(ControlQueue.MAX_RETRY) { queue.markRetry(id, nowMs = CLOCK) }

        val row = queue.all().single()
        assertEquals(ControlQueue.MAX_RETRY, row.retryCount)
        assertEquals(ControlQueueStatus.FAILED, row.status)
        assertTrue("重试到上限后不再补发", queue.pendingForReplay(VIN, nowMs = CLOCK).isEmpty())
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

        val failedCurrent = queue.closeExhausted(VIN, expectedEpoch = 42L, nowMs = CLOCK)

        assertEquals("只返回当前会话真正收口的行 id", listOf(current), failedCurrent)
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
        queue.markRetry(id, nowMs = CLOCK)
        queue.markRetry(id, nowMs = CLOCK)

        val row = queue.all().single()
        assertEquals(2, row.retryCount)
        // 未到上限：仍是 PENDING，Worker 若又被系统杀掉，下一轮还能捡起来。
        assertEquals(ControlQueueStatus.PENDING, row.status)
        assertEquals(1, queue.pendingForReplay(VIN, nowMs = CLOCK).size)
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
        assertTrue(queue.pendingForReplay(VIN, nowMs = CLOCK).isEmpty())
    }

    @Test
    fun `just queued pending is still active one second later`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1_000L)
        val row = queue.find(id)!!

        // 单调校准时钟只往前走 1s；刚入队 1s 的 PENDING 不能被误判过期。
        assertFalse(queue.isExpired(row, nowMs = 1_001L))
        assertTrue(queue.pendingForReplay(VIN, nowMs = 1_001L).isNotEmpty())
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
        queue.markRunning(id, nowMs = CLOCK)
        assertEquals(1, queue.activeCount(VIN, nowMs = CLOCK))

        queue.markFinished(id, ControlQueueStatus.SUCCEEDED)
        assertEquals(0, queue.activeCount(VIN, nowMs = CLOCK))
        assertTrue(queue.pendingForReplay(VIN, nowMs = CLOCK).isEmpty())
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

        assertEquals(2, queue.pendingForReplay(vin = VIN, limit = 2, nowMs = CLOCK).size)
    }

    @Test
    fun `later row yields to an earlier active row`() = runBlocking {
        val first = queue.enqueue(LOCK, VIN, nowMs = 1L)
        val second = queue.enqueue(AC_ON, VIN, nowMs = 2L)

        assertEquals(0, queue.earlierActiveCount(VIN, first, 1L, nowMs = CLOCK))
        assertEquals(1, queue.earlierActiveCount(VIN, second, 2L, nowMs = CLOCK))
    }

    @Test
    fun `markRunning only succeeds once per row`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        assertTrue(queue.markRunning(id, nowMs = CLOCK))
        // 同一行被两个 Worker 拉起时，第二次必须失败，不能再发一遍。
        assertFalse(queue.markRunning(id, nowMs = CLOCK))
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
        assertTrue(queue.pendingForReplay(VIN, nowMs = CLOCK).isEmpty())
        assertEquals(1, queue.uncertainCount(VIN))
        assertEquals(1, queue.activeCount(VIN, nowMs = CLOCK))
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
        assertEquals(0, queue.activeCount(VIN, nowMs = CLOCK))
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
        assertTrue(queue.pendingForReplay(VIN, nowMs = CLOCK).isEmpty())
        assertEquals(1, queue.activeCount(VIN, nowMs = CLOCK))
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

    @Test
    fun `enqueue stores a per-command hard expiry`() = runBlocking {
        val id = queue.enqueue(UNLOCK, VIN, nowMs = 1L)
        val row = queue.all().single()

        assertEquals(id, row.id)
        assertEquals(
            "敏感动作按 2 分钟硬 TTL 入队",
            1L + ControlCommandTtl.SENSITIVE_TTL_MS,
            row.expiresAtMs,
        )
    }

    @Test
    fun `expired pending rows are not replayed or counted active`() = runBlocking {
        val first = queue.enqueue(UNLOCK, VIN, nowMs = 1L)
        val expiredAt = 1L + ControlCommandTtl.ttlMs("解锁") + 1L

        assertTrue(
            "过期行不能进重放集合",
            queue.pendingForReplay(VIN, nowMs = expiredAt).none { it.id == first },
        )
        assertEquals("只剩过期 PENDING 时不能继续挡新指令", 0, queue.activeCount(VIN, nowMs = expiredAt))

        val second = queue.enqueue(LOCK, VIN, nowMs = 2L)
        assertEquals(
            "过期 PENDING 不能算作更早的活动行",
            0,
            queue.earlierActiveCount(VIN, second, 2L, nowMs = expiredAt),
        )
        // 行本身还在，等 Replay/Worker 明确收口；不能靠查询把它“看不见”地跳过。
        assertEquals(ControlQueueStatus.PENDING, queue.status(first))
    }

    @Test
    fun `clock rollback does not resurrect old pending rows`() = runBlocking {
        // 墙钟从 5000 回拨到 1000：入队/开始时间都落在“未来”。
        val pending = queue.enqueue(UNLOCK, VIN, nowMs = 5_000L)
        val uncertain = queue.enqueue(LOCK, VIN, nowMs = 5_100L)
        queue.markRunning(uncertain, nowMs = 5_100L)
        queue.markUncertain(uncertain)

        val row = queue.find(pending)!!
        assertTrue(queue.isExpired(row, nowMs = CLOCK))
        assertFalse("未来入队的行不能再被 claim", queue.markRunning(pending, nowMs = CLOCK))
        assertTrue(queue.pendingForReplay(VIN, nowMs = CLOCK).isEmpty())
        assertEquals(0, queue.activeCount(VIN, nowMs = CLOCK))
        assertEquals("未来开始的 UNCERTAIN 不能继续挡控车", 0, queue.inFlightCount(VIN, nowMs = CLOCK))

        // 这类行既不可 claim，也不能永远占表：expirePending 必须把它收口。
        assertEquals("返回真正收口的行 id", listOf(pending), queue.expirePending(VIN, nowMs = CLOCK))
        assertEquals(ControlQueueStatus.EXPIRED, queue.status(pending))
    }

    @Test
    fun `stale unresolved rows stop blocking after the active window`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 1L)
        queue.markRunning(id, nowMs = 2L)
        queue.markUncertain(id)

        val stillActive = 2L + ControlQueue.UNRESOLVED_ACTIVE_WINDOW_MS
        assertEquals("窗口内仍需等待裁决", 1, queue.activeCount(VIN, nowMs = stillActive))
        assertEquals(1, queue.inFlightCount(VIN, nowMs = stillActive))

        val staleAt = stillActive + 1L
        assertEquals("超过窗口后不能永久挡新指令", 0, queue.activeCount(VIN, nowMs = staleAt))
        assertEquals(0, queue.inFlightCount(VIN, nowMs = staleAt))
        // 只是不再计入活动集合，行仍保留给后续遥测裁决。
        assertEquals(ControlQueueStatus.UNCERTAIN, queue.status(id))
    }

    @Test
    fun `expirePending marks rows expired and drops the session ledger`() = runBlocking {
        val id = queue.enqueue(UNLOCK, VIN, nowMs = 1L, sessionEpoch = 42L)
        val expiredAt = 1L + ControlCommandTtl.ttlMs("解锁") + 1L

        assertEquals(listOf(id), queue.expirePending(VIN, nowMs = expiredAt))

        val row = queue.all().single()
        assertEquals(ControlQueueStatus.EXPIRED, row.status)
        assertEquals(0, queue.activeCount(VIN, nowMs = expiredAt))
        assertNull("过期行不再需要会话归属", queue.sessionEpoch(id))
    }

    @Test
    fun `markRunning refuses a row whose TTL has elapsed`() = runBlocking {
        val id = queue.enqueue(UNLOCK, VIN, nowMs = 1L)
        val expiredAt = 1L + ControlCommandTtl.ttlMs("解锁") + 1L

        assertFalse(queue.markRunning(id, nowMs = expiredAt))
        assertEquals("claim 失败不能把行伪装成 RUNNING", ControlQueueStatus.PENDING, queue.status(id))
    }

    @Test
    fun `markRetry turns an expired row into expired instead of pending`() = runBlocking {
        val id = queue.enqueue(AC_ON, VIN, nowMs = 1L)
        assertTrue(queue.markRunning(id, nowMs = 2L))

        val expiredAt = 1L + ControlCommandTtl.ttlMs("开空调") + 1L
        assertTrue(queue.markRetry(id, nowMs = expiredAt))
        assertEquals(ControlQueueStatus.EXPIRED, queue.status(id))
        assertTrue(queue.pendingForReplay(VIN, nowMs = expiredAt).isEmpty())
    }

    @Test
    fun `unclaimed pending row cannot jump straight to success`() = runBlocking {
        val id = queue.enqueue(LOCK, VIN, nowMs = 100L)

        // 显式迁移表拒绝 PENDING -> SUCCEEDED：成功只能从“已 claim”的 RUNNING 来。
        queue.markFinished(id, ControlQueueStatus.SUCCEEDED)
        assertEquals(ControlQueueStatus.PENDING, queue.find(id)?.status)

        queue.markRunning(id, nowMs = 200L)
        queue.markFinished(id, ControlQueueStatus.SUCCEEDED)
        assertEquals(ControlQueueStatus.SUCCEEDED, queue.find(id)?.status)
    }

    @Test
    fun `active row is the newest still-active command`() = runBlocking {
        val first = queue.enqueue(LOCK, VIN, nowMs = 1L)
        queue.markRunning(first, nowMs = 2L)
        val second = queue.enqueue(AC_ON, VIN, nowMs = 3L)

        val active = queue.activeRow(VIN, nowMs = 4L)

        assertEquals("最新入队的活动行才是展示相位", second, active?.id)
    }

    @Test
    fun `active row ignores an expired pending command`() = runBlocking {
        queue.enqueue(LOCK, VIN, nowMs = 1L)

        // 不 claim，等过 TTL：它已经不会再下发，不能继续占着展示/准入。
        val active = queue.activeRow(VIN, nowMs = 10_000_000L)

        assertNull(active)
    }

    private companion object {
        const val VIN = "LPAB1234567890626"
        const val OTHER_VIN = "LPAB1234567890627"

        /** 测试用固定“当前时刻”：早于所有 TTL，避免用真实墙钟把 fake 时间行判过期。 */
        const val CLOCK = 1_000L

        val LOCK = ControlCommands.byLabel("上锁")!!
        val UNLOCK = ControlCommands.byLabel("解锁")!!
        val AC_ON = ControlCommands.byLabel("开空调")!!
    }
}
