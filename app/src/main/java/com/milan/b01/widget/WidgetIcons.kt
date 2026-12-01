package com.milan.b01.widget

import com.milan.b01.ui.icons.MilanIconKind

/**
 * 小组件四枚按钮用哪一枚图标。
 *
 * 唯一规则：与首页快捷行（`ui/home/QuickControls.kt`）取同一组 [MilanIconKind]，
 * 再由 `ui/icons/MilanIconResources.kt` 的 `actionSurfaceImageRes` 解析成同一个 VectorDrawable。
 * 小组件这一侧不允许出现任何 `R.drawable.ic_tesla_*` 字面量 —— 0.4.8 就是两边各写一份，
 * 才会出现"小组件图标和首页不一样"。
 */
internal object WidgetIcons {

    /**
     * 锁画的是"车现在是什么样"，不是"按下去会发生什么"：已上锁画闭合锁，未上锁画开口锁。
     *
     * 0.4.12 之前是反的（已上锁画开口锁），桌面看上去和车况相反：点了"解锁"之后
     * 锁反而画成闭合，用户以为没生效。
     */
    fun lock(locked: Boolean?): MilanIconKind =
        if (locked == false) MilanIconKind.Unlock else MilanIconKind.Lock

    /**
     * 点亮只认"开口锁"这一侧：闭锁是常态（灰），解锁才是刚生效的动作（绿）。
     * 未知同样灰，避免把"没上报"画成"已解锁"。
     */
    fun lockActive(locked: Boolean?): Boolean = locked == false

    /** 空调：首页用 Snowflake（映射到四花瓣风扇 `ic_tesla_climate`）。 */
    val climate: MilanIconKind = MilanIconKind.Snowflake

    /** 后备箱：与首页同一套开/合双态；未知按闭合画，不把"不知道"画成"已打开"。 */
    fun trunk(open: Boolean?): MilanIconKind =
        if (open == true) MilanIconKind.Trunk else MilanIconKind.TrunkClosed

    /** 寻车：首页用 Horn（映射到实心老式喇叭 `ic_tesla_horn`）。 */
    val findCar: MilanIconKind = MilanIconKind.Horn
}
