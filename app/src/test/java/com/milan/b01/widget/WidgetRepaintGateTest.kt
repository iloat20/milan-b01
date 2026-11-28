package com.milan.b01.widget

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 首次回前台重画的门闩：一个进程只成功重画一次，失败要把机会还给下一次。
 *
 * 这是“装完新包桌面还显示旧四个动作”的兜底路径：不能退化成每次 onResume 都重画，
 * 也不能因为一次 Glance 失败就再也不重画。
 */
class WidgetRepaintGateTest {

    @Test
    fun `repaint runs only once per process`() = runBlocking {
        val gate = WidgetRepaintGate()
        var calls = 0
        val block: suspend () -> Unit = { calls++ }

        gate.repaintOnce(block)
        gate.repaintOnce(block)
        gate.repaintOnce(block)

        assertEquals(1, calls)
    }

    @Test
    fun `failure releases the gate for the next resume`() = runBlocking {
        val gate = WidgetRepaintGate()
        var calls = 0

        try {
            gate.repaintOnce {
                calls++
                error("glance update failed")
            }
        } catch (_: IllegalStateException) {
            // 上一次重画失败：门闩应复位，而不是把这个进程永久标成“已画过”。
        }

        gate.repaintOnce { calls++ }
        assertEquals(2, calls)
    }
}
