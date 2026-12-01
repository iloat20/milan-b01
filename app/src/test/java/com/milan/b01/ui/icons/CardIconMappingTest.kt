package com.milan.b01.ui.icons

import com.milan.b01.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** “车辆状态”和“用车数据”不能复用同一张柱状图图标。 */
class CardIconMappingTest {

    @Test
    fun `车辆状态与用车数据使用不同图标`() {
        assertEquals(R.drawable.ic_tesla_chart, cardSurfaceImageRes(MilanIconKind.Chart))
        assertEquals(R.drawable.ic_tesla_trend, cardSurfaceImageRes(MilanIconKind.Data))
        assertNotEquals(
            cardSurfaceImageRes(MilanIconKind.Chart),
            cardSurfaceImageRes(MilanIconKind.Data),
        )
    }
}
