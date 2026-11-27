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

    /**
     * 解析队列里持久化的指令名。
     *
     * 静态指令仍然走 [byLabel]；精确空调/座椅这类参数化指令没有固定条目，
     * 由 canonical label 还原出同一份 cmdid+state。label 必须能被
     * [climateSpec]/[seatSpec] 解析，否则返回 null，让调用方按“未知指令”结案。
     */
    fun resolve(label: String): ControlCommand? =
        byLabel(label)
            ?: climateSpec(label)?.let { climate(it) }
            ?: seatSpec(label)?.let { seat(it) }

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
        return ControlCommand("170", state, climateLabel(spec))
    }

    /** 精确设定空调的便捷重载；参数非法时抛 [IllegalArgumentException]，调用方应先在 UI 侧夹取。 */
    fun climate(temperatureC: Int, fanLevel: Int, mode: ClimateMode): ControlCommand = climate(
        ClimateSpec(temperatureC, fanLevel, mode),
    )

    /**
     * 座椅加热/通风：0 档表示关闭。
     *
     * 座椅是**锁存状态**，不是瞬时动作：车端会回读每个位置的档位信号，
     * 因此它与空调一样走完整的“下发 → 待确认 → 遥测裁决”链路。
     */
    fun seat(spec: SeatSpec): ControlCommand {
        require(spec.level in SEAT_LEVEL_RANGE) { "座椅档位超出 ${SEAT_LEVEL_RANGE.first}..${SEAT_LEVEL_RANGE.last}" }
        val state = """{"position":"${spec.position.wire}","level":"${spec.level}"}"""
        val label = if (spec.level == 0) {
            "关闭${spec.position.label}座椅${spec.kind.label}"
        } else {
            "${spec.position.label}座椅${spec.kind.label} ${spec.level} 档"
        }
        return ControlCommand(spec.kind.commandId, state, label)
    }

    fun seat(position: SeatPosition, kind: SeatKind, level: Int): ControlCommand =
        seat(SeatSpec(position, kind, level))

    /** 解析“设定空调 24°C 3 档 制冷”；格式不合法返回 null，不做模糊匹配。 */
    fun climateSpec(label: String): ClimateSpec? {
        val match = CLIMATE_LABEL.matchEntire(label) ?: return null
        val temperature = match.groupValues[1].toIntOrNull() ?: return null
        val fan = match.groupValues[2].toIntOrNull() ?: return null
        val mode = ClimateMode.entries.firstOrNull { it.label == match.groupValues[3] } ?: return null
        if (temperature !in TEMPERATURE_RANGE || fan !in FAN_RANGE) return null
        return ClimateSpec(temperature, fan, mode)
    }

    /** 解析“主驾座椅加热 2 档”/“关闭主驾座椅加热”；格式不合法返回 null。 */
    fun seatSpec(label: String): SeatSpec? {
        SEAT_ON_LABEL.matchEntire(label)?.let { match ->
            val position = positionOf(match.groupValues[1]) ?: return null
            val kind = kindOf(match.groupValues[2]) ?: return null
            val level = match.groupValues[3].toIntOrNull() ?: return null
            if (level !in SEAT_LEVEL_RANGE) return null
            return SeatSpec(position, kind, level)
        }
        SEAT_OFF_LABEL.matchEntire(label)?.let { match ->
            val position = positionOf(match.groupValues[1]) ?: return null
            val kind = kindOf(match.groupValues[2]) ?: return null
            return SeatSpec(position, kind, 0)
        }
        return null
    }

    private fun climateLabel(spec: ClimateSpec): String =
        "设定空调 ${spec.temperatureC}°C ${spec.fanLevel} 档 ${spec.mode.label}"

    private fun positionOf(label: String): SeatPosition? =
        SeatPosition.entries.firstOrNull { it.label == label }

    private fun kindOf(label: String): SeatKind? =
        SeatKind.entries.firstOrNull { it.label == label }

    private val TEMPERATURE_RANGE = 16..32
    private val FAN_RANGE = 1..7
    private val SEAT_LEVEL_RANGE = 0..3

    private val CLIMATE_LABEL = Regex("""^设定空调 (\d{2})°C (\d) 档 (自动|制冷|制热|通风)$""")
    private val SEAT_ON_LABEL = Regex("""^(主驾|副驾|左后|右后)座椅(加热|通风) (\d) 档$""")
    private val SEAT_OFF_LABEL = Regex("""^关闭(主驾|副驾|左后|右后)座椅(加热|通风)$""")
}
