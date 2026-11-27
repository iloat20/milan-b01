package com.milan.b01.protocol

/**
 * 一条控车指令：cmdid + state JSON。
 *
 * [momentary] 表示瞬时动作：车端没有一个可以回读的目标状态（鸣笛、解锁充电枪）。
 * 这类指令不能套用“10 分钟待确认”窗口——没有可对照的遥测，等再久也证明不了执行，
 * 只会把其它控车按钮一起锁死。界面对它只能说“已发送/已执行”，不能声称“已生效”。
 */
data class ControlCommand(
    val id: String,
    val state: String,
    val label: String,
    val momentary: Boolean = false,
)

/**
 * 控车指令表。
 *
 * 事实来源：stephenwang1011/leapauto 的 Commands 对象（实车可用的 cmdid/state）。
 * 空调 state 里的字段语义：operate=auto/manual/off、temperature=16..32、windlevel=1..7、
 * mode=cold/hot/nohotcold、circle=in/out、wshld=0/1、position=all/wshld。
 */
object ControlCommands {

    private const val AC_ON_STATE =
        """{"operate":"auto","temperature":"24","windlevel":"2","mode":"nohotcold","circle":"in","wshld":"1","position":"all"}"""
    private const val AC_OFF_STATE =
        """{"operate":"off","temperature":"24","windlevel":"3","mode":"nohotcold","circle":"in","wshld":"1","position":"all"}"""
    private const val QUICK_COOL_STATE =
        """{"operate":"manual","temperature":"18","windlevel":"7","mode":"cold","circle":"in","wshld":"1","position":"all"}"""
    private const val QUICK_HEAT_STATE =
        """{"operate":"manual","temperature":"32","windlevel":"7","mode":"hot","circle":"in","wshld":"1","position":"all"}"""
    private const val QUICK_VENT_STATE =
        """{"operate":"manual","temperature":"24","windlevel":"7","mode":"nohotcold","circle":"out","wshld":"0","position":"all"}"""

    val ALL: List<ControlCommand> = listOf(
        ControlCommand("110", """{"value":"lock"}""", "上锁"),
        ControlCommand("110", """{"value":"unlock"}""", "解锁"),
        ControlCommand("120", """{"value":"true"}""", "鸣笛寻车", momentary = true),
        ControlCommand("130", """{"value":"true"}""", "开后备箱"),
        ControlCommand("130", """{"value":"false"}""", "关后备箱"),
        ControlCommand("230", """{"value":"0"}""", "车窗全关"),
        ControlCommand("230", """{"value":"2"}""", "车窗通风"),
        ControlCommand("170", AC_ON_STATE, "开空调"),
        ControlCommand("170", AC_OFF_STATE, "关空调"),
        ControlCommand("170", QUICK_COOL_STATE, "极速降温"),
        ControlCommand("170", QUICK_HEAT_STATE, "极速升温"),
        ControlCommand("170", QUICK_VENT_STATE, "极速通风"),
        ControlCommand("400", """{"operation":"on"}""", "开哨兵"),
        ControlCommand("400", """{"operation":"off"}""", "关哨兵"),
        ControlCommand("193", """{"value":"start"}""", "开始充电"),
        ControlCommand("193", """{"value":"finish"}""", "停止充电"),
        ControlCommand("192", """{"operation":"unlock"}""", "解锁充电枪", momentary = true),
    )

    fun byLabel(label: String): ControlCommand? = ALL.firstOrNull { it.label == label }
}
