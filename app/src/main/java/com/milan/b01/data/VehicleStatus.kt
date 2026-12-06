package com.milan.b01.data

import com.milan.b01.protocol.ClimateMode
import com.milan.b01.protocol.ControlCommands
import kotlin.math.abs

/**
 * 充电状态位（信号 1149 `chargeState`）。
 *
 * 只有 [CHARGING] 才是真的在充电：之前把"非 0 即充电"当作判定，导致已充满(2)、
 * 预约等待(4)、暂停(6)、故障(3) 都被记成充电中，充电记录因此整夜不断、时长与电量全错。
 */
object ChargeState {
    const val IDLE = 0
    const val CHARGING = 1
    const val COMPLETED = 2
    const val FAULT = 3
    const val SCHEDULED = 4
    const val PAUSED = 6

    fun label(state: Int?): String = when (state) {
        CHARGING -> "充电中"
        COMPLETED -> "已充满"
        FAULT -> "充电故障"
        SCHEDULED -> "预约等待"
        PAUSED -> "充电暂停"
        IDLE -> "未充电"
        null -> "状态未知"
        // 新协议值没见过就保守显示未知，不能冒充"未充电"。
        else -> "状态未知"
    }

    /** 是否是协议里已定义的充电状态；`-1`/新枚举值不能拿来做方向判断。 */
    fun isKnown(state: Int?): Boolean = state == IDLE || state == CHARGING ||
        state == COMPLETED || state == FAULT || state == SCHEDULED || state == PAUSED
}

/** 车况快照的采集时间来源：决定 `capturedAtMs` 能不能作为控车裁决的因果证据。 */
enum class CapturedAtSource {
    /** 服务端返回的采集/生成时间。 */
    SERVER,

    /** 服务端没有给时间，只能退回请求完成时的本机墙钟；不能用于证明“指令之后的新鲜遥测”。 */
    RECEIVE_TIME_FALLBACK,
}

/** 一次车况快照。字段缺失保持 null，界面按缺失渲染。 */
data class VehicleStatus(
    val vin: String,
    val capturedAtMs: Long,
    val soc: Double?,
    val rangeKm: Double?,
    val odometerKm: Double?,
    val insideTempC: Double?,
    val gear: String?,
    val locked: Boolean?,
    val chargeState: Int?,
    val chargeRemainMinutes: Double?,
    val speedKmh: Double?,
    val tyrePressures: List<Double?>,
    val latitude: Double?,
    val longitude: Double?,
    val signals: Map<String, String>,
    /**
     * [capturedAtMs] 是否来自服务端快照时间。
     *
     * 默认 SERVER 是为了让大量只构造 `VehicleStatus` 的纯函数单测保持原语义；
     * 生产仓储在服务端没给时间时必须显式传 RECEIVE_TIME_FALLBACK。
     */
    val capturedAtSource: CapturedAtSource = CapturedAtSource.SERVER,
    /** 本机收到这份车况的时间（墙钟）；服务端时间可能有钟差，首页合并 effect 时用它。 */
    val receivedAtMs: Long = 0L,
) {
    /** 遥测时间是否具备裁决资格；本机接收时间不能被当成车端采集时间。 */
    val hasServerCapturedAt: Boolean get() = capturedAtSource == CapturedAtSource.SERVER

    /** 仅 state=1 视为充电中；2/4/6 是等价于"已停止"的中间态。 */
    val isCharging: Boolean get() = chargeState == ChargeState.CHARGING

    /** 车窗开合；状态键或百分比信号任一为准，未上报时为 null。 */
    val windowOpen: Boolean? get() = StatusMapper.windowOpen(signals)

    /** 四扇车窗逐个读数：左前/右前/左后/右后。 */
    val windows: List<CarWindow> get() = StatusMapper.windowStates(signals)

    /** 哨兵模式三态：信号缺失时为 null。 */
    val sentryOn: Boolean? get() = StatusMapper.sentryOn(signals)

    /** 充电相关状态文案，界面统一走这里。 */
    val chargeLabel: String get() = ChargeState.label(chargeState)
}

/**
 * 单扇车窗的读数。
 *
 * `closed` 与 `percent` 都缺失时是"未上报"：不因整车聚合说"关着"就补"关"，也不拿邻窗百分比顶替。
 */
data class CarWindow(
    val label: String,
    val closed: Boolean?,
    val percent: Double? = null,
    val closing: Boolean = false,
) {

    /** 界面文案：过渡态 > 百分比 > 布尔 > 未上报；百分比比状态键更精确，优先用。 */
    val stateLabel: String get() = when {
        closing -> "正在关"
        percent != null && percent > 0.0 -> "开 ${percent.toInt()}%"
        percent != null -> "关"
        closed == true -> "开"
        closed == false -> "关"
        else -> "未上报"
    }
}

/** 把命名信号映射成车况快照。 */
object StatusMapper {

    fun map(
        vin: String,
        capturedAtMs: Long,
        signals: Map<String, String>,
        capturedAtSource: CapturedAtSource = CapturedAtSource.SERVER,
    ): VehicleStatus {
        return VehicleStatus(
            vin = vin,
            capturedAtMs = capturedAtMs,
            capturedAtSource = capturedAtSource,
            soc = number(signals, "soc") ?: number(signals, "preciseSoc"),
            rangeKm = number(signals, "expectedMileage")
                ?: number(signals, "liveRemainingRange")
                ?: number(signals, "electricRangeStandard"),
            odometerKm = number(signals, "totalMileage"),
            insideTempC = temperature(signals, "interiorTemp"),
            gear = signals["gearStatus"],
            locked = bool01(signals["driverDoorLockStatus"]),
            chargeState = int(signals, "chargeState"),
            chargeRemainMinutes = number(signals, "chargeRemainTime"),
            speedKmh = number(signals, "speed"),
            tyrePressures = listOf(
                number(signals, "leftFrontTirePressure"),
                number(signals, "rightFrontTirePressure"),
                number(signals, "leftRearTirePressure"),
                number(signals, "rightRearTirePressure"),
            ),
            latitude = number(signals, "latitude"),
            longitude = number(signals, "longitude"),
            signals = signals,
            receivedAtMs = System.currentTimeMillis(),
        )
    }

    private fun value(signals: Map<String, String>, key: String): String? =
        signals[key]?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    private fun number(signals: Map<String, String>, key: String): Double? =
        value(signals, key)?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun int(signals: Map<String, String>, key: String): Int? = number(signals, key)?.toInt()

    /**
     * 温度信号容错解析：车端/服务端有车型会把单位一起塞进值里（"24.5℃"、"24°C"、"24.5 C"），
     * 直接 `toDoubleOrNull` 会一律判成"未上报"——车内温度"获取不到/很慢"多半是这个原因。
     * 只留数字、小数点和负号，再按常见车厢温度区间过滤，避免把"999"（无效占位）当真实读数。
     */
    private fun temperature(signals: Map<String, String>, key: String): Double? {
        val raw = value(signals, key) ?: return null
        val cleaned = raw.replace('，', '.').replace(',', '.')
            .filter { it.isDigit() || it == '.' || it == '-' }
        return cleaned.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it in -40.0..90.0 }
    }

    /** 统一的布尔信号归一：服务端可能给 0/1，也可能给 true/True/on/open。 */
    fun parseBool(raw: String?): Boolean? = when (raw?.trim()?.lowercase()) {
        "1", "true", "on", "open", "opened", "opening" -> true
        "0", "false", "off", "close", "closed", "closing" -> false
        else -> null
    }

    private fun bool01(raw: String?): Boolean? = parseBool(raw)

    /**
     * 用本地镜像拼一份"能立刻画出来"的车况：冷启动要两次网络往返，先用上次快照渲染，
     * 网络回来后再校准；缺字段保持 null，不补默认值（补了就成假遥测）。
     */
    fun fromSnapshot(snapshot: StatusSnapshot, vin: String): VehicleStatus = VehicleStatus(
        vin = vin,
        capturedAtMs = snapshot.updatedAtMs,
        // 镜像没有记录时间来源；这份只用于下发前状态/首帧展示，不能冒充服务端采集时间参与裁决。
        capturedAtSource = CapturedAtSource.RECEIVE_TIME_FALLBACK,
        soc = snapshot.soc?.toDouble(),
        rangeKm = snapshot.rangeKm?.toDouble(),
        odometerKm = snapshot.odometerKm,
        insideTempC = snapshot.insideTempC,
        gear = snapshot.gear,
        locked = snapshot.locked,
        chargeState = snapshot.chargeState,
        chargeRemainMinutes = snapshot.chargeRemainMinutes,
        speedKmh = snapshot.speedKmh,
        tyrePressures = snapshot.tyrePressures,
        latitude = snapshot.latitude,
        longitude = snapshot.longitude,
        signals = buildMap {
            snapshot.locked?.let { put("driverDoorLockStatus", if (it) "1" else "0") }
            snapshot.acOn?.let { put("acSwitch", if (it) "1" else "0") }
            snapshot.sentryOn?.let { put("sentryMode", if (it) "1" else "0") }
            // 未知就**不写**：以前默认 false 会伪造一个"后备箱已关/车窗已关"的遥测，
            // 乐观状态与裁决都会把它当成证据。
            snapshot.trunkOpen?.let { put("bbcmBackDoorStatus", if (it) "1" else "0") }
            snapshot.windowOpen?.let { open ->
                WINDOW_STATUS_KEYS.forEach { put(it, if (open) "1" else "0") }
            }
        },
        // 镜像的 updatedAt 就是本机最后一次成功写入的时间，可以直接与 effect 时间比较。
        receivedAtMs = snapshot.updatedAtMs,
    )

    /** 胎压原始值可能是 bar 或 kPa，>10 视为 kPa；非有限值按缺失处理。 */
    fun normalisePressure(raw: Double?): Double? = raw?.takeIf { it.isFinite() }
        ?.let { if (abs(it) > 10) it / 100.0 else it }

    private val WINDOW_STATUS_KEYS = listOf(
        "driverWindowStatus",
        "rightFrontWindowStatus",
        "leftRearWindowStatus",
        "rightRearWindowStatus",
    )
    private val WINDOW_PERCENT_KEYS = listOf(
        "leftFrontWindowPercent",
        "rightFrontWindowPercent",
        "leftRearWindowPercent",
        "rightRearWindowPercent",
    )

    /**
     * 通风微开时状态键可能不更新，百分比信号 >0 同样算开启。
     *
     * “关着”必须有四个车窗都上报关闭才成立：只收到一个 closed 信号、另外三个缺失时，
     * 以前会被当成“全部关闭”，首页文案和车窗方向按钮都会跟着错。只要任意一个信号
     * 证明开着，仍然返回 true（正向证据不需要完整）。
     */
    fun windowOpen(signals: Map<String, String>): Boolean? {
        val anyOpen = WINDOW_STATUS_KEYS.any { parseBool(value(signals, it)) == true } ||
            WINDOW_PERCENT_KEYS.any {
                val percent = value(signals, it)?.removeSuffix("%")?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() } ?: 0.0
                percent > 0.0
            }
        if (anyOpen) return true
        if (!windowKnown(signals)) return null
        return false
    }

    fun sentryOn(signals: Map<String, String>): Boolean? = bool01(signals["sentryMode"])

    /**
     * 四扇车窗的逐个读数。
     *
     * 聚合的 [windowOpen] 只回答"有没有任意一扇开着"，回答不了"哪一扇、开多大"；
     * 状态键和百分比键在这里一一对应，缺失的窗位单独给 null，不用邻窗或整车状态顶替。
     */
    fun windowStates(signals: Map<String, String>): List<CarWindow> {
        fun percent(key: String): Double? =
            value(signals, key)?.removeSuffix("%")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }

        fun window(label: String, statusKey: String, percentKey: String) = CarWindow(
            label = label,
            closed = parseBool(value(signals, statusKey)),
            percent = percent(percentKey),
            closing = isClosing(value(signals, statusKey)),
        )

        return listOf(
            window("左前", "driverWindowStatus", "leftFrontWindowPercent"),
            window("右前", "rightFrontWindowStatus", "rightFrontWindowPercent"),
            window("左后", "leftRearWindowStatus", "leftRearWindowPercent"),
            window("右后", "rightRearWindowStatus", "rightRearWindowPercent"),
        )
    }

    /**
     * 这辆车到底有没有**完整**上报过车窗状态。
     *
     * [windowOpen] 在“全部关闭”和“只报了一个窗口”两种情况下都可能返回 false/null，
     * 但事后裁决必须分得清：前者是“关闭”的证据，后者是“没有证据”，不能拿来判失败。
     *
     * `closing` 是“正在关”的过渡态，不是“已经关好”：四个窗口都报 closing 时不能当作
     * 全关证据，否则首页会提前显示“车窗已关”，裁决也会把还没到位的指令判成成功。
     */
    fun windowKnown(signals: Map<String, String>): Boolean {
        val anyClosing = WINDOW_STATUS_KEYS.any { isClosing(value(signals, it)) }
        val statusesKnown = WINDOW_STATUS_KEYS.all {
            val raw = value(signals, it)
            parseBool(raw) != null && !isClosing(raw)
        }
        // 百分比全 0 只有在没有任何窗口处于 closing 时才算“全关”。
        // 以前用 `statusesKnown || percentsKnown`，四个 status 都是 closing、四个百分比都是 0
        // 时仍会返回 true，把“正在关”误判成“已经关好”。
        val percentsKnown = WINDOW_PERCENT_KEYS.all {
            value(signals, it)?.removeSuffix("%")?.toDoubleOrNull()?.isFinite() == true
        }
        return statusesKnown || (percentsKnown && !anyClosing)
    }

    private fun isClosing(raw: String?): Boolean = raw?.trim()?.lowercase() == "closing"

    /** 空调开关的原始信号；未上报时为 null（不要用 false 冒充"关着"）。 */
    fun acOn(signals: Map<String, String>): Boolean? = bool01(signals["acSwitch"])

    /** 后备箱开合；未上报或仍在 `closing` 过渡态时为 null。 */
    fun trunkOpen(signals: Map<String, String>): Boolean? {
        val raw = value(signals, "bbcmBackDoorStatus")
        if (isClosing(raw)) return null
        return bool01(raw)
    }

    /**
     * 座舱只读模型：只从已命名的原始信号重建，不依赖任何后端 DTO。
     *
     * `acOperateMode` 的取值在不同车型上有 `auto/manual/off` 和 `0/1/2` 两种；
     * 这里只认前一种明确语义，数字留给原始信号页，不猜成自动/手动。
     */
    fun climate(signals: Map<String, String>): ClimateStatus {
        return ClimateStatus(
            setTempC = number(signals, "acSetting")?.takeIf { it in 10.0..40.0 },
            fanLevel = int(signals, "acAirVolume")?.takeIf { it in 1..7 },
            auto = when (value(signals, "acOperateMode")?.lowercase()) {
                "auto" -> true
                "manual" -> false
                else -> null
            },
            thermalLabel = when (value(signals, "climateMode")?.lowercase()) {
                "cold" -> "制冷"
                "hot" -> "制热"
                "nohotcold" -> "通风"
                else -> null
            },
            recirculationLabel = when (value(signals, "recirculationMode")?.lowercase()) {
                "in", "inside", "inner" -> "内循环"
                "out", "outside", "outer" -> "外循环"
                else -> null
            },
            defrost = parseBool(value(signals, "windshieldDefrost")),
        )
    }

    /**
     * 控车成功后车端遥测可能滞后数秒，先按指令语义翻转本地信号，
     * 避免"点了通风仍显示已关闭"。非状态类指令原样返回。
     */
    fun optimisticSignals(signals: Map<String, String>, label: String): Map<String, String> {
        ControlCommands.climateSpec(label)?.let { spec ->
            val thermal = when (spec.mode) {
                ClimateMode.COOL -> "cold"
                ClimateMode.HEAT -> "hot"
                ClimateMode.AUTO, ClimateMode.VENT -> "nohotcold"
            }
            return SignalOverlay.merge(signals, mapOf(
                "acSwitch" to "1",
                "acSetting" to "${spec.temperatureC}",
                "acAirVolume" to "${spec.fanLevel}",
                "climateMode" to thermal,
                "acOperateMode" to if (spec.mode == ClimateMode.AUTO) "auto" else "manual",
                "recirculationMode" to if (spec.mode == ClimateMode.VENT) "out" else "in",
            ))
        }
        val patch = when (label) {
            // 2 = 留缝微开（约 15%），5 = 四窗各降 50%；车端只回报开/关，百分比由本地下发值推定。
            "车窗通风" -> WINDOW_STATUS_KEYS.associateWith { "1" } +
                WINDOW_PERCENT_KEYS.associateWith { "15" }
            "车窗半开" -> WINDOW_STATUS_KEYS.associateWith { "1" } +
                WINDOW_PERCENT_KEYS.associateWith { "50" }
            "车窗全关" -> WINDOW_STATUS_KEYS.associateWith { "0" } +
                WINDOW_PERCENT_KEYS.associateWith { "0" }
            "开哨兵" -> mapOf("sentryMode" to "1")
            "关哨兵" -> mapOf("sentryMode" to "0")
            "开空调", "极速降温", "极速升温", "极速通风" -> mapOf("acSwitch" to "1")
            // 除霜/除味都拉起空调；除味写命名值 out/nohotcold（climate() 只认符号值，写数字 0 会变未知）。
            "前挡除霜" -> mapOf("acSwitch" to "1", "windshieldDefrost" to "1", "acAirVolume" to "5")
            "换气除味" -> mapOf("acSwitch" to "1", "recirculationMode" to "out", "climateMode" to "nohotcold")
            // 遮阳帘只有全开/全关两档：乐观值直接写成 100/0，与 1724 的 0..100 语义一致。
            "开遮阳帘" -> mapOf("roofOpening" to "100")
            "关遮阳帘" -> mapOf("roofOpening" to "0")
            "开电池预热" -> mapOf("batteryThermalRequest" to "4")
            "关电池预热" -> mapOf("batteryThermalRequest" to "0")
            "关空调" -> mapOf("acSwitch" to "0")
            "开后备箱" -> mapOf("bbcmBackDoorStatus" to "1")
            "关后备箱" -> mapOf("bbcmBackDoorStatus" to "0")
            "开始充电" -> mapOf("chargeState" to "${ChargeState.CHARGING}")
            "停止充电" -> mapOf("chargeState" to "${ChargeState.IDLE}")
            "上锁" -> mapOf("driverDoorLockStatus" to "1")
            "解锁" -> mapOf("driverDoorLockStatus" to "0")
            else -> return signals
        }
        return SignalOverlay.merge(signals, patch)
    }
}
