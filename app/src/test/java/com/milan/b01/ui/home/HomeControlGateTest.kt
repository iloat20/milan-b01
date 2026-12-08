package com.milan.b01.ui.home

import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 控车闸门必须在 HTTP 发出之前就挡住第二次点击。 */
class HomeControlGateTest {

    @Test
    fun `启动中的指令优先占住闸门`() {
        assertEquals(
            ControlGate.Running(CommandKey.Static.LOCK),
            controlGate(HomeUiState(startingCommand = CommandKey.Static.LOCK)),
        )
    }

    @Test
    fun `启动完成后由 runningCommand 继续占住闸门`() {
        assertEquals(
            ControlGate.Running(CommandKey.Static.UNLOCK),
            controlGate(HomeUiState(runningCommand = CommandKey.Static.UNLOCK)),
        )
    }

    @Test
    fun `结果未知时禁用全部按钮但不指名任何指令`() {
        val gate = controlGate(HomeUiState(uncertainCommand = "上锁"))
        assertEquals(ControlGate.Blocked, gate)
        // 以前这里塞的是哨兵文案，卡片靠"非 null"判断禁用；现在禁用是一个独立状态，
        // 不会因为某个指令改名叫"（结果确认中）"就静默放行。
        assertFalse(gate.isOpen)
        assertTrue(ControlGate.Open.isOpen)
    }

    @Test
    fun `没有在途指令时闸门放行`() {
        assertEquals(ControlGate.Open, controlGate(HomeUiState()))
    }

    @Test
    fun `busy 只落在真正在跑的那一条上`() {
        val gate = ControlGate.Running(CommandKey.Static.LOCK)
        assertTrue(gate.busyWith(ControlCommands[CommandKey.Static.LOCK]))
        assertFalse(gate.busyWith(ControlCommands[CommandKey.Static.UNLOCK]))
        assertFalse(ControlGate.Open.busyWith(ControlCommands[CommandKey.Static.LOCK]))
        assertFalse(ControlGate.Blocked.busyWith(ControlCommands[CommandKey.Static.LOCK]))
    }
}
