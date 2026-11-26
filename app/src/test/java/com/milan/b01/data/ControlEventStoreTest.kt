package com.milan.b01.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 事件账本：同一条指令只能记一次，裁决改判要覆盖而不是追加。 */
@RunWith(RobolectricTestRunner::class)
class ControlEventStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MilanDatabase
    private lateinit var store: ControlEventStore

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = ControlEventStore(context, database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `unconfirmed event is overwritten by later confirmation`() = runBlocking {
        store.record(1L, VIN, "开空调", ControlEventOutcome.UNCONFIRMED, atMs = 100L)
        store.record(1L, VIN, "开空调", ControlEventOutcome.CONFIRMED, atMs = 200L)

        val events = store.since(VIN, 0L)

        assertEquals(1, events.size)
        assertEquals(ControlEventOutcome.CONFIRMED, events.single().outcome)
        assertEquals(200L, events.single().atMs)
        assertEquals(ControlEnergyKind.CLIMATE, events.single().energyKind)
    }

    @Test
    fun `events are filtered by vehicle and time window`() = runBlocking {
        store.record(1L, VIN, "开空调", ControlEventOutcome.CONFIRMED, atMs = 100L)
        store.record(2L, VIN, "上锁", ControlEventOutcome.CONFIRMED, atMs = 500L)
        store.record(3L, "OTHER-VIN", "开哨兵", ControlEventOutcome.CONFIRMED, atMs = 300L)

        val events = store.since(VIN, 200L)

        assertEquals(1, events.size)
        assertEquals("上锁", events.single().commandType)
        assertEquals(ControlEnergyKind.OTHER, events.single().energyKind)
    }

    @Test
    fun `prune removes events older than the evidence window`() = runBlocking {
        val now = 10_000_000_000L
        store.record(1L, VIN, "开空调", ControlEventOutcome.CONFIRMED, atMs = now)
        store.record(2L, VIN, "开空调", ControlEventOutcome.CONFIRMED, atMs = now - 121L * DAY_MS)

        store.prune(now)

        val events = store.since(VIN, 0L)
        assertEquals(1, events.size)
        assertTrue(events.single().pendingId == 1L)
    }

    private companion object {
        const val VIN = "LPAB1234567890626"
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
