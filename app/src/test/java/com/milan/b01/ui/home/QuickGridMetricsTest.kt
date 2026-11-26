package com.milan.b01.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快捷控车网格的列数判据在 JVM 上直接断言，不依赖 Robolectric/模拟器。
 *
 * 宽度取的是"容器实测宽度"：屏幕宽减去 HomeScreen 的左右页边距
 * （窄屏 MilanSpacing.screen = 20dp，宽屏 28dp）。
 * 最小格宽取图标本身的 64dp，判据下限因此落在"容器 280dp"：所有直板手机都是单行四项。
 */
class QuickGridMetricsTest {

    private val minCellDp = 64
    private val gapDp = 8

    private fun px(dp: Int, density: Float) = (dp * density).toInt()

    private fun columnsFor(screenDp: Int, density: Float, horizontalPaddingDp: Int): Int {
        val contentDp = screenDp - horizontalPaddingDp * 2
        return quickColumnCount(
            availableWidthPx = px(contentDp, density),
            minCellPx = px(minCellDp, density),
            gapPx = px(gapDp, density),
        )
    }

    @Test
    fun `直板手机也排成一行四项`() {
        // 360dp 是最常见的宽度；320dp 是能跑这个 App 的窄屏下限。
        listOf(320, 360, 393, 411).forEach { screen ->
            listOf(1.0f, 2.0f, 2.75f, 3.0f, 3.5f).forEach { density ->
                assertEquals(
                    "screen=$screen density=$density",
                    COLUMNS_WIDE,
                    columnsFor(screenDp = screen, density = density, horizontalPaddingDp = 20),
                )
            }
        }
    }

    @Test
    fun `700dp 折叠屏展开或平板排四列`() {
        listOf(1.0f, 2.0f, 2.75f, 3.5f).forEach { density ->
            assertEquals(
                "density=$density",
                COLUMNS_WIDE,
                columnsFor(screenDp = 700, density = density, horizontalPaddingDp = 28),
            )
        }
    }

    @Test
    fun `600dp 宽屏（原有页面断点）也是四列`() {
        listOf(1.0f, 2.0f, 2.75f, 3.5f).forEach { density ->
            assertEquals(
                "density=$density",
                COLUMNS_WIDE,
                columnsFor(screenDp = 600, density = density, horizontalPaddingDp = 28),
            )
        }
    }

    @Test
    fun `阈值边界：刚好放得下四格走四列，少一像素退回两列`() {
        val density = 2.75f
        val minCell = px(minCellDp, density)
        val gap = px(gapDp, density)
        val exact = minCell * COLUMNS_WIDE + gap * (COLUMNS_WIDE - 1)

        assertEquals(COLUMNS_WIDE, quickColumnCount(exact, minCell, gap))
        assertEquals(COLUMNS_NARROW, quickColumnCount(exact - 1, minCell, gap))
    }

    @Test
    fun `四列时每格都能达到最小可读宽度`() {
        val density = 2.75f
        val width = px(700 - 28 * 2, density)
        val minCell = px(minCellDp, density)
        val gap = px(gapDp, density)

        assertEquals(COLUMNS_WIDE, quickColumnCount(width, minCell, gap))
        val cell = (width - gap * (COLUMNS_WIDE - 1)) / COLUMNS_WIDE
        assertTrue("cell=$cell minCell=$minCell", cell >= minCell)
    }

    @Test
    fun `360dp 单行四列时每格仍容得下 64dp 图标且两侧有余量`() {
        val density = 2.75f
        val width = px(360 - 20 * 2, density)
        val minCell = px(minCellDp, density)
        val gap = px(gapDp, density)

        assertEquals(COLUMNS_WIDE, quickColumnCount(width, minCell, gap))
        val cell = (width - gap * (COLUMNS_WIDE - 1)) / COLUMNS_WIDE
        val slack = (cell - minCell) / density
        assertTrue("每侧留白 ${slack / 2}dp，格子不该比图标还窄", slack >= 8f)
    }

    @Test
    fun `无上限约束（横向可滚动容器）按四列处理`() {
        // Compose 的 Constraints.Infinity 用大整数表示无上限
        val minCell = px(minCellDp, 2.75f)
        val gap = px(gapDp, 2.75f)
        assertEquals(COLUMNS_WIDE, quickColumnCount(Int.MAX_VALUE, minCell, gap))
    }
}
