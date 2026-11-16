package com.milan.b01.protocol

/** 一条控车指令：cmdid + state JSON。 */
data class ControlCommand(val id: String, val state: String, val label: String)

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

    val ALL: List<ControlCommand> = listOf(
        ControlCommand("110", """{"value":"lock"}""", "上锁"),
        ControlCommand("110", """{"value":"unlock"}""", "解锁"),
        ControlCommand("120", """{"value":"true"}""", "鸣笛寻车"),
        ControlCommand("130", """{"value":"true"}""", "开后备箱"),
        ControlCommand("130", """{"value":"false"}""", "关后备箱"),
        ControlCommand("230", """{"value":"0"}""", "车窗全关"),
        ControlCommand("230", """{"value":"2"}""", "车窗通风"),
        ControlCommand("170", AC_ON_STATE, "开空调"),
        ControlCommand("170", AC_OFF_STATE, "关空调"),
        ControlCommand("170", QUICK_COOL_STATE, "极速降温"),
        ControlCommand("170", QUICK_HEAT_STATE, "极速升温"),
        ControlCommand("193", """{"value":"start"}""", "开始充电"),
        ControlCommand("193", """{"value":"finish"}""", "停止充电"),
        ControlCommand("192", """{"operation":"unlock"}""", "解锁充电枪"),
    )

    /** 界面分组，顺序即展示顺序。 */
    object Groups {
        val LOCK: List<ControlCommand> = listOf(byLabel("上锁"), byLabel("解锁"), byLabel("鸣笛寻车")).filterNotNull()
        val AC: List<ControlCommand> = listOf("开空调", "关空调", "极速降温", "极速升温").mapNotNull { byLabel(it) }
        val BODY: List<ControlCommand> =
            listOf("开后备箱", "关后备箱", "车窗全关", "车窗通风").mapNotNull { byLabel(it) }
        val CHARGE: List<ControlCommand> = listOf("开始充电", "停止充电", "解锁充电枪").mapNotNull { byLabel(it) }
    }

    fun byLabel(label: String): ControlCommand? = ALL.firstOrNull { it.label == label }
}
