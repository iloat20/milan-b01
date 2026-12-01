package com.milan.b01.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** 控车闸门必须在 HTTP 发出之前就挡住第二次点击。 */
class HomeControlGateTest {

    @Test
    fun `启动中的指令优先占住闸门`() {
        assertEquals(
            "上锁",
            controlGate(HomeUiState(startingCommand = "上锁")),
        )
    }

    @Test
    fun `启动完成后由 runningCommand 继续占住闸门`() {
        assertEquals(
            "解锁",
            controlGate(HomeUiState(runningCommand = "解锁")),
        )
    }

    @Test
    fun `结果未知时用哨兵值禁用全部按钮`() {
        assertEquals(
            "（结果确认中）",
            controlGate(HomeUiState(uncertainCommand = "上锁")),
        )
    }
}
