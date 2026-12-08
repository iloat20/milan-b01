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
    /**
     * 指令身份。指令表里的条目显式写 [CommandKey.Static]；其它构造方（精确空调、单测里的临时指令）
     * 不写就由 label 还原，还原不出已知指令时是 [CommandKey.Legacy]。
     */
    val key: CommandKey = CommandKey.parse(label),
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

    /** 前挡除霜：官方矩阵口径——制冷 + 外循环 + 风量 5 档，出风只吹前风挡。 */
    private const val DEFROST_STATE =
        """{"operate":"manual","temperature":"24","windlevel":"5","mode":"cold","circle":"out","wshld":"1","position":"wshld"}"""

    /** 换气除味：官方矩阵的 deodorize——不强制冷热、外循环、最大风，全出风口。 */
    private const val AIR_REFRESH_STATE =
        """{"operate":"manual","temperature":"24","windlevel":"7","mode":"nohotcold","circle":"out","wshld":"0","position":"all"}"""

    val ALL: List<ControlCommand> = listOf(
        ControlCommand("110", """{"value":"lock"}""", "上锁", key = CommandKey.Static.LOCK),
        ControlCommand("110", """{"value":"unlock"}""", "解锁", key = CommandKey.Static.UNLOCK),
        ControlCommand("120", """{"value":"true"}""", "鸣笛寻车", momentary = true, key = CommandKey.Static.HONK),
        ControlCommand("130", """{"value":"true"}""", "开后备箱", key = CommandKey.Static.TRUNK_OPEN),
        ControlCommand("130", """{"value":"false"}""", "关后备箱", key = CommandKey.Static.TRUNK_CLOSE),
        ControlCommand("230", """{"value":"0"}""", "车窗全关", key = CommandKey.Static.WINDOW_CLOSE),
        ControlCommand("230", """{"value":"2"}""", "车窗通风", key = CommandKey.Static.WINDOW_VENT),
        // 230 只有 0/2/5 三个语义值，没有“全开”：5 = 四窗各降 50%（官方案例目录口径）。
        ControlCommand("230", """{"value":"5"}""", "车窗半开", key = CommandKey.Static.WINDOW_HALF),
        ControlCommand("170", AC_ON_STATE, "开空调", key = CommandKey.Static.AC_ON),
        ControlCommand("170", AC_OFF_STATE, "关空调", key = CommandKey.Static.AC_OFF),
        ControlCommand("170", QUICK_COOL_STATE, "极速降温", key = CommandKey.Static.QUICK_COOL),
        ControlCommand("170", QUICK_HEAT_STATE, "极速升温", key = CommandKey.Static.QUICK_HEAT),
        ControlCommand("170", QUICK_VENT_STATE, "极速通风", key = CommandKey.Static.QUICK_VENT),
        // 两条具名组合，仍是 cmdId=170：除霜有 `windshieldDefrost` 可回读，除味只能靠 acSwitch/外循环近似裁决。
        ControlCommand("170", DEFROST_STATE, "前挡除霜", key = CommandKey.Static.DEFROST),
        ControlCommand("170", AIR_REFRESH_STATE, "换气除味", key = CommandKey.Static.AIR_REFRESH),
        // 240 遮阳帘按 API.md 矩阵口径 10/0；0.9.5 目录写的是 5，无实车证据前不用那一版。
        ControlCommand("240", """{"value":"10"}""", "开遮阳帘", key = CommandKey.Static.SHADE_OPEN),
        ControlCommand("240", """{"value":"0"}""", "关遮阳帘", key = CommandKey.Static.SHADE_CLOSE),
        // 160 电池预热：ptcon 开 / ptcoff 关，回读位是 `batteryThermalRequest`=4。
        ControlCommand("160", """{"value":"ptcon"}""", "开电池预热", key = CommandKey.Static.BATTERY_PREHEAT_ON),
        ControlCommand("160", """{"value":"ptcoff"}""", "关电池预热", key = CommandKey.Static.BATTERY_PREHEAT_OFF),
        ControlCommand("400", """{"operation":"on"}""", "开哨兵", key = CommandKey.Static.SENTRY_ON),
        ControlCommand("400", """{"operation":"off"}""", "关哨兵", key = CommandKey.Static.SENTRY_OFF),
        ControlCommand("193", """{"value":"start"}""", "开始充电", key = CommandKey.Static.CHARGE_START),
        ControlCommand("193", """{"value":"finish"}""", "停止充电", key = CommandKey.Static.CHARGE_STOP),
        ControlCommand("192", """{"operation":"unlock"}""", "解锁充电枪", momentary = true, key = CommandKey.Static.CHARGE_GUN_UNLOCK),
    )

    /** 首页卡片每次重组都会查表；线性扫描 25 条指令没有必要，改成一次构建的索引。 */
    private val BY_LABEL: Map<String, ControlCommand> = ALL.associateBy { it.label }

    fun byLabel(label: String): ControlCommand? = BY_LABEL[label]

    private val BY_KEY: Map<CommandKey.Static, ControlCommand> =
        ALL.mapNotNull { command -> (command.key as? CommandKey.Static)?.let { it to command } }.toMap()

    /**
     * 代码里已经知道是哪条指令时用这个，不要写 `byLabel("上锁")`：
     * 枚举项写错直接编译失败；字符串写错只会得到 null，按钮悄悄变成不可用。
     *
     * 只用来解析持久化数据、小组件/磁贴 Intent 里的字符串时才走 [byLabel] / [resolve]。
     */
    operator fun get(key: CommandKey.Static): ControlCommand = BY_KEY.getValue(key)

    /**
     * 解析队列里持久化的指令名。
     *
     * 静态指令仍然走 [byLabel]；精确空调这类参数化指令没有固定条目，
     * 由 canonical label 还原出同一份 cmdid+state。label 必须能被
     * [climateSpec] 解析，否则返回 null，让调用方按“未知指令”结案。
     */
    fun resolve(label: String): ControlCommand? =
        byLabel(label)
            ?: climateSpec(label)?.let { climate(it) }

    /**
     * 精确设定空调：温度 16..32°C、风量 1..7、模式自动/制冷/制热/通风。
     *
     * `自动`沿用开空调的 `nohotcold`，由车端根据设定温度决定冷热；
     * `通风`走外循环且关闭除霜，避免在不需要制冷/制热时把 PTC 拉起来。
     */
    fun climate(spec: ClimateSpec): ControlCommand {
        require(spec.temperatureC in TEMPERATURE_RANGE) { "空调温度超出 ${TEMPERATURE_RANGE.first}..${TEMPERATURE_RANGE.last}" }
        require(spec.fanLevel in FAN_RANGE) { "空调风量超出 ${FAN_RANGE.first}..${FAN_RANGE.last}" }
        val operate = if (spec.mode == ClimateMode.AUTO) "auto" else "manual"
        val mode = when (spec.mode) {
            ClimateMode.COOL -> "cold"
            ClimateMode.HEAT -> "hot"
            ClimateMode.AUTO, ClimateMode.VENT -> "nohotcold"
        }
        val circle = if (spec.mode == ClimateMode.VENT) "out" else "in"
        val wshld = if (spec.mode == ClimateMode.VENT) "0" else "1"
        val state = """{"operate":"$operate","temperature":"${spec.temperatureC}",""" +
            """"windlevel":"${spec.fanLevel}","mode":"$mode","circle":"$circle",""" +
            """"wshld":"$wshld","position":"all"}"""
        return ControlCommand("170", state, climateLabel(spec), key = CommandKey.Climate(spec))
    }

    /** 精确设定空调的便捷重载；参数非法时抛 [IllegalArgumentException]，调用方应先在 UI 侧夹取。 */
    fun climate(temperatureC: Int, fanLevel: Int, mode: ClimateMode): ControlCommand = climate(
        ClimateSpec(temperatureC, fanLevel, mode),
    )

    /** 解析“设定空调 24°C 3 档 制冷”；格式不合法返回 null，不做模糊匹配。 */
    fun climateSpec(label: String): ClimateSpec? {
        val match = CLIMATE_LABEL.matchEntire(label) ?: return null
        val temperature = match.groupValues[1].toIntOrNull() ?: return null
        val fan = match.groupValues[2].toIntOrNull() ?: return null
        val mode = ClimateMode.entries.firstOrNull { it.label == match.groupValues[3] } ?: return null
        if (temperature !in TEMPERATURE_RANGE || fan !in FAN_RANGE) return null
        return ClimateSpec(temperature, fan, mode)
    }

    private fun climateLabel(spec: ClimateSpec): String =
        "设定空调 ${spec.temperatureC}°C ${spec.fanLevel} 档 ${spec.mode.label}"

    private val TEMPERATURE_RANGE = 16..32
    private val FAN_RANGE = 1..7

    private val CLIMATE_LABEL = Regex("""^设定空调 (\d{2})°C (\d) 档 (自动|制冷|制热|通风)$""")
}
