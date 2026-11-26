package com.milan.b01.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class FreshnessRulesTest {

    private val now = 1_700_000_000_000L

    private fun at(ageMs: Long, pollSeconds: Int = 30): Freshness =
        FreshnessRules.of(now - ageMs, now, pollSeconds)

    @Test
    fun `没有快照时显示未同步`() {
        val freshness = FreshnessRules.of(0L, now, 30)
        assertEquals(FreshnessLevel.UNKNOWN, freshness.level)
        assertEquals("未同步", freshness.text)
    }

    @Test
    fun `一分钟内不显示秒数`() {
        assertEquals(FreshnessLevel.FRESH, at(2_000).level)
        assertEquals("刚刚更新", at(2_000).text)
        assertEquals("刚刚更新", at(10_000).text)
        assertEquals("刚刚更新", at(59_000).text)
        // 首页顶栏不再出现“N 秒前”；秒级倒计时只会让人盯着数字看。
        assertEquals(false, at(59_000).text.contains("秒"))
    }

    @Test
    fun `超过两倍轮询间隔才算滞后`() {
        // 30 秒轮询 → 60 秒阈值；61 秒才提示，不是每次慢半拍都报警。
        assertEquals(FreshnessLevel.FRESH, at(61_000, pollSeconds = 60).level)
        assertEquals("1 分钟前", at(61_000, pollSeconds = 60).text)
        assertEquals(FreshnessLevel.STALE, at(61_000).level)
        assertEquals("数据滞后 1 分钟", at(61_000).text)
    }

    @Test
    fun `两分钟轮询时四分钟阈值`() {
        assertEquals(60_000L, FreshnessRules.staleAfterMs(15))
        assertEquals(240_000L, FreshnessRules.staleAfterMs(120))
        assertEquals(FreshnessLevel.FRESH, at(90_000, pollSeconds = 60).level)
        assertEquals(FreshnessLevel.STALE, at(121_000, pollSeconds = 60).level)
    }

    @Test
    fun `超过十五分钟按休眠处理`() {
        val freshness = at(16 * 60_000L)
        assertEquals(FreshnessLevel.SLEEPING, freshness.level)
        assertEquals("16 分钟未更新", freshness.text)
    }

    @Test
    fun `超过一小时按小时显示`() {
        assertEquals("3 小时未更新", at(3 * 3_600_000L).text)
    }

    @Test
    fun `时钟回拨不显示负数`() {
        val freshness = FreshnessRules.of(now + 30_000L, now, 30)
        assertEquals(FreshnessLevel.FRESH, freshness.level)
        assertEquals("刚刚更新", freshness.text)
    }
}
