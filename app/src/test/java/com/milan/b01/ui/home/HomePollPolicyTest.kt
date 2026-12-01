package com.milan.b01.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 轮询节奏与单飞闸门的纯 JVM 边界。 */
class HomePollPolicyTest {

    @Test
    fun `云端数据仍新鲜时前后台切换只等剩余时间`() {
        assertFalse(
            HomePollPolicy.shouldLoadNow(
                nowMs = 10_000L,
                updatedAtMs = 1_000L,
                pollSeconds = 30,
                cloudStatus = true,
                failures = 0,
            ),
        )
        assertEquals(
            21_000L,
            HomePollPolicy.delayMs(
                nowMs = 10_000L,
                updatedAtMs = 1_000L,
                pollSeconds = 30,
                cloudStatus = true,
                failures = 0,
            ),
        )
    }

    @Test
    fun `云端数据超过一个周期或只有缓存时立即请求`() {
        assertTrue(
            HomePollPolicy.shouldLoadNow(
                nowMs = 31_000L,
                updatedAtMs = 1_000L,
                pollSeconds = 30,
                cloudStatus = true,
                failures = 0,
            ),
        )
        assertEquals(
            30_000L,
            HomePollPolicy.delayMs(
                nowMs = 31_000L,
                updatedAtMs = 1_000L,
                pollSeconds = 30,
                cloudStatus = true,
                failures = 0,
            ),
        )
        assertTrue(
            HomePollPolicy.shouldLoadNow(
                nowMs = 2_000L,
                updatedAtMs = 1_000L,
                pollSeconds = 30,
                cloudStatus = false,
                failures = 0,
            ),
        )
        assertEquals(
            30_000L,
            HomePollPolicy.delayMs(
                nowMs = 2_000L,
                updatedAtMs = 1_000L,
                pollSeconds = 30,
                cloudStatus = false,
                failures = 0,
            ),
        )
    }

    @Test
    fun `连续失败按基础间隔指数退避并封顶`() {
        assertEquals(30_000L, delay(pollSeconds = 30, failures = 1))
        assertEquals(60_000L, delay(pollSeconds = 30, failures = 2))
        assertEquals(120_000L, delay(pollSeconds = 30, failures = 3))
        assertEquals(240_000L, delay(pollSeconds = 30, failures = 4))
        assertEquals(240_000L, delay(pollSeconds = 30, failures = 5))
        // 用户设置比上限更慢时，以设置本身为准，不能被“5 分钟封顶”反向加速。
        assertEquals(600_000L, delay(pollSeconds = 600, failures = 1))
    }

    @Test
    fun `失败后回到前台先立即重试一次`() {
        assertTrue(
            HomePollPolicy.shouldLoadNow(
                nowMs = 2_000L,
                updatedAtMs = 1_000L,
                pollSeconds = 30,
                cloudStatus = true,
                failures = 1,
            ),
        )
    }

    @Test
    fun `单飞闸门把并发请求折叠成结束后再跑一次`() {
        val gate = HomeLoadGate()
        assertTrue(gate.begin(showIndicator = false))
        assertFalse(gate.begin(showIndicator = true))
        assertEquals(true, gate.end())
        assertTrue(gate.begin(showIndicator = false))
        assertNull(gate.end())

        assertTrue(gate.begin(showIndicator = false))
        assertFalse(gate.begin(showIndicator = false))
        gate.clearQueue()
        assertNull(gate.end())
    }

    private fun delay(pollSeconds: Int, failures: Int): Long =
        HomePollPolicy.delayMs(
            nowMs = 100_000L,
            updatedAtMs = 1_000L,
            pollSeconds = pollSeconds,
            cloudStatus = true,
            failures = failures,
        )
}
