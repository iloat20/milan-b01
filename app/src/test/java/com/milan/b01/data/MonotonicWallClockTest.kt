package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MonotonicWallClock] 单调校准语义：正常推进采用墙钟；墙钟前跳/回拨时只按单调增量走，不倒退。
 * 时钟来源由测试注入，不依赖 Robolectric 与真机时钟。
 */
class MonotonicWallClockTest {

    @Test
    fun `normal advance adopts wall clock within tolerance`() {
        var wall = 1_000L
        var elapsed = 100L
        val clock = MonotonicWallClock({ wall }, { elapsed })

        assertEquals(1_000L, clock.nowMs())
        wall = 1_500L
        elapsed = 500L
        assertEquals(1_500L, clock.nowMs())
    }

    @Test
    fun `forward jump follows monotonic delta instead of jumped wall`() {
        var wall = 100_000L
        var elapsed = 10_000L
        val clock = MonotonicWallClock({ wall }, { elapsed })
        clock.nowMs()

        // 墙钟前跳 10 分钟，但单调时钟只走了 1s；不能跟着墙钟跳到 700_000。
        wall = 700_000L
        elapsed = 11_000L

        assertEquals(101_000L, clock.nowMs())
    }

    @Test
    fun `rollback does not go backwards`() {
        var wall = 100_000L
        var elapsed = 10_000L
        val clock = MonotonicWallClock({ wall }, { elapsed })
        clock.nowMs()

        // 墙钟回拨到 50_000；返回值必须仍沿单调增量推进，不能退回 50_000。
        wall = 50_000L
        elapsed = 11_000L

        assertEquals(101_000L, clock.nowMs())
    }

    @Test
    fun `successive reads are monotonic`() {
        var wall = 0L
        var elapsed = 0L
        val clock = MonotonicWallClock({ wall }, { elapsed })

        var previous = clock.nowMs()
        repeat(5) {
            wall += 100L
            elapsed += 100L
            val now = clock.nowMs()
            assertTrue("now=$now 不应早于 previous=$previous", now >= previous)
            previous = now
        }
    }
}
