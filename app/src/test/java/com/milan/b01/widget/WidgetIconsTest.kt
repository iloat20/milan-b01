package com.milan.b01.widget

import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.icons.actionSurfaceImageRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    fun `widget kinds follow home quick actions`() {
        // 首页 QuickControls.kt：已上锁 → Unlock；未上锁/未知 → Lock
        assertEquals(MilanIconKind.Unlock, WidgetIcons.lock(true))
        assertEquals(MilanIconKind.Lock, WidgetIcons.lock(false))
        assertEquals(MilanIconKind.Lock, WidgetIcons.lock(null))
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
