package com.milan.b01.ui.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 趋势图横轴抽稀：30 天窗口不能再一个点一个标签。
 *
 * 断言点：数量上限、首尾必在、严格递增、7 天窗口不抽稀。
 */
class TrendLabelsTest {

    @Test
    fun `七天窗口每个点都显示`() {
        assertEquals((0..6).toList(), trendLabelIndices(7))
        assertEquals((0..4).toList(), trendLabelIndices(5))
    }

    @Test
    fun `三十天窗口压缩到上限以内`() {
        val indices = trendLabelIndices(30)
        assertTrue("count=${indices.size}", indices.size <= MAX_TREND_TICKS)
        assertEquals(0, indices.first())
        assertEquals(29, indices.last())
        assertTrue("indices=$indices", indices.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun `任意长度都不会超过上限且首尾必在`() {
        (1..120).forEach { count ->
            val indices = trendLabelIndices(count)
            assertTrue("count=$count size=${indices.size}", indices.size <= MAX_TREND_TICKS)
            assertEquals("count=$count", 0, indices.first())
            assertEquals("count=$count", count - 1, indices.last())
        }
    }

    @Test
    fun `空数据不产生标签位`() {
        assertEquals(emptyList<Int>(), trendLabelIndices(0))
    }
}
