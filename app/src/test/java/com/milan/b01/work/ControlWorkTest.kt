package com.milan.b01.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Work 命名：重放去重完全建立在这条规则上。
 *
 * 同一个队列行必须永远映射到同一个工作名（这样 `ExistingWorkPolicy.KEEP`
 * 才能把重复重放挡掉），不同的行必须映射到不同的名字（否则两条指令会互相吞掉）。
 */
class ControlWorkTest {

    @Test
    fun `work name is stable per pending row`() {
        assertEquals(ControlWork.nameFor(7), ControlWork.nameFor(7))
    }

    @Test
    fun `different pending rows do not collide`() {
        assertNotEquals(ControlWork.nameFor(1), ControlWork.nameFor(2))
    }

    /** 版式固定下来：老 Work 记录与日志里已经出现过这个名字。 */
    @Test
    fun `work name keeps the milan prefix`() {
        assertEquals("milan_control_42", ControlWork.nameFor(42))
    }
}
