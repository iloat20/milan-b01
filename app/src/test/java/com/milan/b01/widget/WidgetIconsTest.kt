package com.milan.b01.widget

import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.icons.actionSurfaceImageRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 小组件图标必须和首页快捷行同源。
 *
 * 0.4.8 的 bug：小组件在 `ControlWidget.kt` 里直接写 `R.drawable.ic_tesla_*`，
 * 首页走 `ui/icons/MilanIcons.kt` 的 `actionSurfaceImageRes`；两边各有一份映射，
 * 后备箱/锁一旦只改一边，桌面就和首页"不是同一套图标"。这里把四条对应关系钉死。
 */
class WidgetIconsTest {

    @Test
    fun `widget lock icon follows vehicle state`() {
        // 0.4.13：图标画车况而不是下一步动作 —— 已上锁 = 闭合锁，解锁 = 开口锁。
        assertEquals(MilanIconKind.Lock, WidgetIcons.lock(true))
        assertEquals(MilanIconKind.Unlock, WidgetIcons.lock(false))
        // 状态未知时按闭合画（不把"不知道"画成"已解锁"），同时不点亮。
        assertEquals(MilanIconKind.Lock, WidgetIcons.lock(null))
        // 闭锁是常态，灰；只有解锁（开口锁）这一侧点亮。
        assertFalse(WidgetIcons.lockActive(true))
        assertTrue(WidgetIcons.lockActive(false))
        assertFalse(WidgetIcons.lockActive(null))
        // 首页空调固定 Snowflake
        assertEquals(MilanIconKind.Snowflake, WidgetIcons.climate)
        // 首页后备箱：打开 → Trunk，关闭/未知 → TrunkClosed
        assertEquals(MilanIconKind.Trunk, WidgetIcons.trunk(true))
        assertEquals(MilanIconKind.TrunkClosed, WidgetIcons.trunk(false))
        assertEquals(MilanIconKind.TrunkClosed, WidgetIcons.trunk(null))
        // 首页寻车固定 Horn
        assertEquals(MilanIconKind.Horn, WidgetIcons.findCar)
    }

    @Test
    fun `every widget kind resolves through the home mapping`() {
        val kinds = listOf(
            WidgetIcons.lock(true),
            WidgetIcons.lock(false),
            WidgetIcons.climate,
            WidgetIcons.trunk(true),
            WidgetIcons.trunk(false),
            WidgetIcons.findCar,
        )
        for (kind in kinds) {
            assertNotNull("$kind 在首页映射里没有对应 drawable", actionSurfaceImageRes(kind))
        }
    }
}
