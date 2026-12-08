package com.milan.b01.ui.icons

import com.milan.b01.R

/*
 * 图标 kind 到 VectorDrawable 的映射。
 *
 * 放在独立文件里，和 400 行棘轮的绘制文件分开：新增 kind 只动这里，
 * 不会把 `MilanIcons.kt` 的 Canvas 分支持续推长。
 */

/** 小尺寸状态行/车身卡可用的共享线稿/实心资源；没有的继续走 Canvas。 */
internal fun actionIconRes(kind: MilanIconKind): Int? = when (kind) {
    MilanIconKind.Lock -> R.drawable.ic_action_lock

    MilanIconKind.Unlock -> R.drawable.ic_action_unlock

    // 后备箱没有 18dp 矢量版：状态行/车身卡走 Canvas，首页/小组件不在快捷行展示。
    MilanIconKind.Trunk -> null

    MilanIconKind.TrunkClosed -> null

    MilanIconKind.Window -> R.drawable.ic_action_window

    MilanIconKind.WindowClosed -> R.drawable.ic_window_closed

    MilanIconKind.WindowAjar -> R.drawable.ic_window_ajar

    MilanIconKind.WindowHalf -> R.drawable.ic_window_half

    MilanIconKind.Horn -> R.drawable.ic_tesla_horn

    MilanIconKind.Snowflake -> R.drawable.ic_action_climate

    MilanIconKind.Cooling -> R.drawable.ic_climate_snowflake

    MilanIconKind.Fan -> R.drawable.ic_tesla_climate

    MilanIconKind.Defrost -> R.drawable.ic_climate_defrost

    MilanIconKind.Bolt -> R.drawable.ic_action_bolt

    else -> null
}

/**
 * 一级动作的实心 glyph；首页快捷动作与 4×2 小组件**共用这一份**，是唯一出口。
 * 小组件（Glance）不许直接写 `R.drawable.ic_tesla_*`，否则两边各改一半就会"图标和首页不一样"。
 */
internal fun actionSurfaceImageRes(kind: MilanIconKind): Int? = when (kind) {
    MilanIconKind.Lock -> R.drawable.ic_tesla_lock

    MilanIconKind.Unlock -> R.drawable.ic_tesla_unlock

    // 后备箱回到 0.3.99 那一版线稿（`ic_action_trunk`，开/合共用）：0.4.8–0.4.10 的双态
    // 车侧车模 24dp 下像“一辆车”，用户明确要求改回原来的，小组件跟着首页同一份。
    // 车身卡仍用 ic_tesla_trunk 行李箱 glyph。
    MilanIconKind.Trunk -> R.drawable.ic_action_trunk

    MilanIconKind.TrunkClosed -> R.drawable.ic_action_trunk

    MilanIconKind.Snowflake -> R.drawable.ic_tesla_climate

    MilanIconKind.Bolt -> R.drawable.ic_tesla_bolt

    MilanIconKind.Shield -> R.drawable.ic_tesla_sentry

    MilanIconKind.Horn -> R.drawable.ic_tesla_horn

    else -> null
}
