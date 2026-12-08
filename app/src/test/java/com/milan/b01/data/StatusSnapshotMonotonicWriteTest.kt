package com.milan.b01.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 镜像写入的单调保护。
 *
 * 进程级单飞是根因修复；这里钉住最后一道防线：即使上层漏掉一条刷新路径，
 * 晚返回的旧服务端帧也不能把小组件的时间戳/锁态打回上一帧。
 */
@RunWith(RobolectricTestRunner::class)
class StatusSnapshotMonotonicWriteTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clear() {
        StatusMirror.clear(context)
    }

    @Test
    fun `更旧的服务端帧不覆盖新帧`() {
        assertTrue(StatusMirror.write(context, frame(soc = 60, atMs = 2_000L)))
        assertFalse(StatusMirror.write(context, frame(soc = 40, atMs = 1_000L)))

        assertEquals("镜像必须保留较新的帧", 60, StatusMirror.peekObserved(context)?.soc)
        assertEquals(2_000L, StatusMirror.peekObserved(context)?.updatedAtMs)
    }

    @Test
    fun `同一采集时间允许更新派生字段`() {
        assertTrue(StatusMirror.write(context, frame(soc = 60, atMs = 2_000L)))
        assertTrue(StatusMirror.write(context, frame(soc = 61, atMs = 2_000L)))

        assertEquals(61, StatusMirror.peekObserved(context)?.soc)
    }

    @Test
    fun `接收时间回退帧不参与新旧比较`() {
        assertTrue(StatusMirror.write(context, frame(soc = 60, atMs = 2_000L)))
        // 服务端没给时间时 capturedAtMs 是本机接收时间，不能拿它和上一次服务端时间比大小。
        assertTrue(
            StatusMirror.write(
                context,
                frame(soc = 30, atMs = 1_000L, source = CapturedAtSource.RECEIVE_TIME_FALLBACK),
            ),
        )

        assertEquals(30, StatusMirror.peekObserved(context)?.soc)
    }

    @Test
    fun `换车后不沿用上一台车的时间戳`() {
        assertTrue(StatusMirror.write(context, frame(vin = "VIN-A", soc = 60, atMs = 2_000L)))
        assertTrue(StatusMirror.write(context, frame(vin = "VIN-B", soc = 40, atMs = 1_000L)))

        assertEquals("VIN-B", StatusMirror.peekObserved(context)?.vin)
        assertEquals(40, StatusMirror.peekObserved(context)?.soc)
    }

    @Test
    fun `时钟大幅回拨时接受新帧而不是长期冻结`() {
        assertTrue(StatusMirror.write(context, frame(soc = 60, atMs = 10_000_000L)))
        // 超过 2 分钟的回退更像车机时钟校正；继续拒绝会让镜像冻结到时钟追上来。
        assertTrue(StatusMirror.write(context, frame(soc = 30, atMs = 1_000_000L)))

        assertEquals(30, StatusMirror.peekObserved(context)?.soc)
    }

    private fun frame(
        vin: String = "VIN-A",
        soc: Int,
        atMs: Long,
        source: CapturedAtSource = CapturedAtSource.SERVER,
    ) = StatusSnapshot(
        vin = vin,
        soc = soc,
        updatedAtMs = atMs,
        capturedAtSource = source,
    )
}
