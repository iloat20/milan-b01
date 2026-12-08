package com.milan.b01.ui.home

import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.Vehicle
import com.milan.b01.protocol.CommandKey
import com.milan.b01.ui.control.ControlFeedbackCopy
import com.milan.b01.ui.control.surfaceCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * 首页顶部提示条与小组件一行必须从同一套分级词出：给定 pendingLabel + pendingAtMs + now，
 * 同一时刻首页 banner 文案与小组件 surfaceCopy 逐字相同。
 */
class HomeFeedbackConsistencyTest {

    private val now = 1_000_000L

    @Test
    fun `home banner and widget line agree across wait windows`() {
        val fixtures = listOf(
            Window("上锁", 1_000L, "上锁 正在下发"),
            Window("上锁", 5_000L, "上锁 正在唤醒车辆"),
            Window("上锁", 29_900L, "上锁 正在唤醒车辆"),
            Window("上锁", 30_000L, "上锁 已下发，等待车辆确认"),
            Window("上锁", 95_000L, "上锁 未确认，可能已执行"),
        )

        fixtures.forEach { fixture ->
            val state = HomeUiState(
                vehicle = Vehicle(vin = "V1", carType = "B01", nickname = "我的 B01"),
                runningCommand = CommandKey.parse(fixture.label),
                pendingAtMs = now - fixture.elapsedMs,
            )
            val homeFeedback = state.bannerFeedback()
            assertNotNull("首页在途相位必须派生出反馈", homeFeedback)
            val homeLine = ControlFeedbackCopy.banner(homeFeedback, now)!!.message

            val snapshot = StatusSnapshot(
                vin = "V1",
                pendingLabel = fixture.label,
                pendingAtMs = now - fixture.elapsedMs,
            )
            val widgetLine = snapshot.surfaceCopy(now)!!.widgetLine

            assertEquals(fixture.expected, homeLine)
            assertEquals(fixture.expected, widgetLine)
            assertEquals(homeLine, widgetLine)
        }
    }

    @Test
    fun `queued command merges into home state`() {
        val current = HomeUiState(vehicle = Vehicle(vin = "V1", carType = "B01", nickname = "我的 B01"))
        val snapshot = StatusSnapshot(
            vin = "V1",
            pendingLabel = "上锁",
            queuedLabel = "解锁",
            pendingAtMs = now - 1_000L,
        )

        val merged = current.withSurfacePhase(snapshot)

        assertEquals(CommandKey.Static.LOCK, merged.runningCommand)
        assertEquals("解锁", merged.queuedCommand)
        assertEquals(now - 1_000L, merged.pendingAtMs)
    }

    private data class Window(val label: String, val elapsedMs: Long, val expected: String)
}
