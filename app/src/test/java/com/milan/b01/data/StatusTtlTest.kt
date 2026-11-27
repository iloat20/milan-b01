package com.milan.b01.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 系统时钟回拨时，不能因为 `now - at` 变成负数就让旧状态永久有效。 */
class StatusTtlTest {

    @Test
    fun `fresh only within the ttl and never for future timestamps`() {
        assertTrue(StatusTtl.isFresh(nowMs = 1_000L, atMs = 500L, ttlMs = 500L))
        assertFalse(StatusTtl.isFresh(nowMs = 1_001L, atMs = 500L, ttlMs = 500L))
        assertFalse("时钟回拨/未来时间戳必须判过期", StatusTtl.isFresh(nowMs = 500L, atMs = 1_000L, ttlMs = 500L))
        assertFalse("缺失时间戳不能当成新鲜", StatusTtl.isFresh(nowMs = 1_000L, atMs = 0L, ttlMs = 500L))
    }
}
