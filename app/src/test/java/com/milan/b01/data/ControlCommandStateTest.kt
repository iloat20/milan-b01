package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 显式状态机表：数据库字符串没变，但非法迁移必须可读地拒绝。 */
class ControlCommandStateTest {

    @Test
    fun `confirmed success allows no rewrite`() {
        ControlCommandState.of(ControlQueueStatus.SUCCEEDED)?.let { from ->
            assertTrue(from.terminal)
            assertEquals(
                "CONFIRMED -> FAILED",
                ControlCommandTransitions.violation(ControlQueueStatus.SUCCEEDED, ControlQueueStatus.FAILED),
            )
        }
        assertNotNull(ControlCommandState.of(ControlQueueStatus.EXPIRED))
    }

    @Test
    fun `late confirmation can correct a failed row`() {
        assertTrue(
            ControlCommandTransitions.isAllowed(
                ControlCommandState.FAILED,
                ControlCommandState.CONFIRMED,
            ),
        )
        assertTrue(
            ControlCommandTransitions.isAllowed(
                ControlCommandState.UNVERIFIED,
                ControlCommandState.CONFIRMED,
            ),
        )
        // 从未允许下发的行不能被翻成成功。
        assertFalse(
            ControlCommandTransitions.isAllowed(
                ControlCommandState.CANCELLED,
                ControlCommandState.CONFIRMED,
            ),
        )
        assertFalse(
            ControlCommandTransitions.isAllowed(
                ControlCommandState.EXPIRED,
                ControlCommandState.CONFIRMED,
            ),
        )
    }

    @Test
    fun `unclaimed command cannot become success`() {
        assertFalse(
            ControlCommandTransitions.isAllowed(
                ControlCommandState.QUEUED,
                ControlCommandState.CONFIRMED,
            ),
        )
        assertTrue(
            ControlCommandTransitions.isAllowed(
                ControlCommandState.SENDING,
                ControlCommandState.CONFIRMED,
            ),
        )
        assertNull(
            ControlCommandTransitions.violation(
                ControlQueueStatus.PENDING,
                ControlQueueStatus.FAILED,
            ),
        )
    }
}
