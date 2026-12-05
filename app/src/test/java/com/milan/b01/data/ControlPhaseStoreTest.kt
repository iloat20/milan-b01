package com.milan.b01.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 控车相位互斥：桌面同一时刻只能显示一种相位，不能让"执行中"盖住"已排队"。 */
@RunWith(RobolectricTestRunner::class)
class ControlPhaseStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `requeue clears the in-flight marker`() {
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true, updatedAtMs = 1_000L))
        ControlPhaseStore.begin(context, "解锁", VIN)
        assertEquals("解锁", StatusMirror.peek(context)?.pendingLabel)

        // 发送失败/待机重试回到队列：桌面必须从"执行中"退回"已排队"。
        ControlPhaseStore.queue(context, "解锁", VIN, ttlMs = 2 * 60_000)

        val snapshot = StatusMirror.peek(context)
        assertNull(snapshot?.pendingLabel)
        assertEquals("解锁", snapshot?.queuedLabel)
    }

    @Test
    fun `finish clears every phase`() {
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true, updatedAtMs = 1_000L))
        ControlPhaseStore.begin(context, "解锁", VIN)
        ControlPhaseStore.finish(context, null, failed = false, vin = VIN)

        val snapshot = StatusMirror.peek(context)
        assertNull(snapshot?.pendingLabel)
        assertNull(snapshot?.queuedLabel)
        assertNull(snapshot?.controlMessage)
    }

    @Test
    fun `late finish with an old row id cannot clear a newer phase`() {
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true, updatedAtMs = 1_000L))
        ControlPhaseStore.begin(context, "解锁", VIN, pendingId = 11L)
        // 用户紧接着又点了上锁：新相位带新 id，应该能覆盖旧的“执行中”。
        ControlPhaseStore.queue(context, "上锁", VIN, ttlMs = 2 * 60_000, pendingId = 22L)
        assertEquals(22L, StatusMirror.peek(context)?.activeControlId)

        // 第一条的迟到回执只能清自己；不能把第二条刚写的“已排队”清掉。
        ControlPhaseStore.finish(context, "旧回执", failed = true, vin = VIN, pendingId = 11L)

        val snapshot = StatusMirror.peek(context)
        assertEquals("上锁", snapshot?.queuedLabel)
        assertEquals(22L, snapshot?.activeControlId)
        assertNull(snapshot?.pendingLabel)

        ControlPhaseStore.finish(context, null, failed = false, vin = VIN, pendingId = 22L)
        assertNull(StatusMirror.peek(context)?.queuedLabel)
        assertEquals(0L, StatusMirror.peek(context)?.activeControlId)
    }

    @Test
    fun `older begin cannot overwrite a newer queued command`() {
        StatusMirror.write(context, StatusSnapshot(vin = VIN, locked = true, updatedAtMs = 1_000L))
        ControlPhaseStore.queue(context, "上锁", VIN, ttlMs = 2 * 60_000, pendingId = 20L)

        // Worker 被系统压后，旧指令的 begin 才到：不能把新的“已排队”顶成旧“执行中”。
        ControlPhaseStore.begin(context, "解锁", VIN, pendingId = 10L)

        val snapshot = StatusMirror.peek(context)
        assertEquals("上锁", snapshot?.queuedLabel)
        assertNull(snapshot?.pendingLabel)
        assertEquals(20L, snapshot?.activeControlId)
    }

    private companion object {
        const val VIN = "VIN-A"
    }
}
