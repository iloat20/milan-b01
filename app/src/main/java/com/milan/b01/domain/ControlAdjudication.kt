package com.milan.b01.domain

import com.milan.b01.data.ChargeState
import com.milan.b01.data.ControlPreStateSource
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.PendingControlCommand
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.CommandKey

/** 一条指令与车端遥测的对照结果。 */
enum class ControlVerdict {
    /** 遥测已经符合指令期望的状态：指令生效了。 */
    MATCH,

    /** 遥测明确显示状态**没变**：要么还没执行到，要么根本没执行。 */
    MISMATCH,

    /** 这条指令在遥测里没有对应字段（鸣笛、解锁充电枪），或对应字段本轮没上报。 */
    UNOBSERVABLE,
}

/** 裁决可用的时间窗：一条指令最多等这么久，超过就按"没生效"结案。 */
const val ADJUDICATION_WINDOW_MS = 10L * 60 * 1000

/** 指令下发前，目标状态在遥测里是否已经成立。没有这个前提，`MATCH` 不能证明是本指令造成的。 */
object ControlPreState {
    const val MATCH = "MATCH"
    const val MISMATCH = "MISMATCH"
    const val UNKNOWN = "UNKNOWN"

    fun of(verdict: ControlVerdict): String = when (verdict) {
        ControlVerdict.MATCH -> MATCH
        ControlVerdict.MISMATCH -> MISMATCH
        ControlVerdict.UNOBSERVABLE -> UNKNOWN
    }
}

/**
 * 事后裁决：把 `UNCERTAIN` 的指令与一次新鲜的车况对照，得出终态。
 *
 * 为什么需要它：Worker 被系统杀掉时，HTTP 请求可能已经到了服务端，也可能没发出去，
 * 本地没有任何证据。写 `CANCELLED` 是在编造一个"确定没执行"的结论；
 * 而车端的门锁/充电/后备箱状态是**独立于这条指令**的证据——它不会因为我们没收到回执就消失。
 *
 * 四个前提条件（代码里都显式检查了，不是隐含假设）：
 * 1. 快照必须比指令**新**（`capturedAtMs >= issuedAtMs`）。旧快照里的"已上锁"证明不了
 *    这次上锁成功——那可能是上一小时留下的状态。
 * 2. **下发前状态必须是 `MISMATCH`**。如果下发前已经是目标状态（`MATCH`），
 *    或者没有记录（`UNKNOWN`），之后的 `MATCH` 也可能只是用户手动操作/原有状态，
 *    不能归因给这条指令；这种情况只能落 `UNVERIFIED`。
 * 3. 只有 `MATCH` 能证明"执行了"。`MISMATCH` 在窗口内不算失败：车端遥测本来就慢几十秒。
 * 4. 没有对应遥测/没有先后因果证据的指令永远不可能被"证明"，只能等窗口耗尽后按未确认结案。
 *
 * 这个文件全是纯函数（不碰 Context / DB），因此裁决规则可以在纯 JVM 上被逐一枚举验证。
 */
object ControlAdjudication {

    /**
     * 动作结果可以被用户后续手动操作覆盖的指令：到期 MISMATCH 只能算“无法确认”，
     * 不能写成“未生效”。上锁/空调/哨兵/充电是锁存状态，到期不变仍判 FAILED。
     */
    private fun isTransient(key: CommandKey): Boolean = when (key) {
        CommandKey.Static.TRUNK_OPEN,
        CommandKey.Static.TRUNK_CLOSE,
        CommandKey.Static.WINDOW_VENT,
        CommandKey.Static.WINDOW_HALF,
        CommandKey.Static.WINDOW_CLOSE -> true

        CommandKey.Static.LOCK,
        CommandKey.Static.UNLOCK,
        CommandKey.Static.HONK,
        CommandKey.Static.AC_ON,
        CommandKey.Static.AC_OFF,
        CommandKey.Static.QUICK_COOL,
        CommandKey.Static.QUICK_HEAT,
        CommandKey.Static.QUICK_VENT,
        CommandKey.Static.DEFROST,
        CommandKey.Static.AIR_REFRESH,
        CommandKey.Static.SHADE_OPEN,
        CommandKey.Static.SHADE_CLOSE,
        CommandKey.Static.BATTERY_PREHEAT_ON,
        CommandKey.Static.BATTERY_PREHEAT_OFF,
        CommandKey.Static.SENTRY_ON,
        CommandKey.Static.SENTRY_OFF,
        CommandKey.Static.CHARGE_START,
        CommandKey.Static.CHARGE_STOP,
        CommandKey.Static.CHARGE_GUN_UNLOCK -> false

        is CommandKey.Climate, is CommandKey.Legacy -> false
    }

    /** 某一类控车动作在遥测里的对应字段。 */
    fun verdict(commandLabel: String, status: VehicleStatus): ControlVerdict =
        verdict(CommandKey.parse(commandLabel), status)

    /**
     * 指令 → 遥测对照字段。
     *
     * 这里是**穷举 when**：新增一条 [CommandKey.Static] 而没写它的裁决规则，编译直接失败。
     * 旧版按 label 字符串 `when`，漏一条只会落进 `else` 变成“不可观测”，
     * 指令永远等不到确认、到期只能标记未确认——是静默退化，不是编译错误。
     */
    fun verdict(key: CommandKey, status: VehicleStatus): ControlVerdict = when (key) {
        CommandKey.Static.LOCK -> locked(status, expected = true)
        CommandKey.Static.UNLOCK -> locked(status, expected = false)

        // 精确设定空调会开启空调；温度/风量本身不参与“执行与否”的裁决。
        is CommandKey.Climate -> ac(status, expected = true)

        CommandKey.Static.AC_ON,
        CommandKey.Static.QUICK_COOL,
        CommandKey.Static.QUICK_HEAT,
        CommandKey.Static.QUICK_VENT,
        CommandKey.Static.AIR_REFRESH -> ac(status, expected = true)
        CommandKey.Static.AC_OFF -> ac(status, expected = false)

        // 除霜有独立回读位：只看 `windshieldDefrost`，不用 acSwitch 代替——
        // 空调开着但没开除霜，两者是不同的事实。
        CommandKey.Static.DEFROST -> defrost(status, expected = true)

        // 遮阳帘看开度百分比：>0 就是开了，不要求正好 100。
        CommandKey.Static.SHADE_OPEN -> sunshade(status, expected = true)
        CommandKey.Static.SHADE_CLOSE -> sunshade(status, expected = false)

        // 电池预热只认 `batteryThermalRequest=4`（预热运行中）；其它值都不是"正在预热"的正面证据。
        CommandKey.Static.BATTERY_PREHEAT_ON -> preheat(status, expected = true)
        CommandKey.Static.BATTERY_PREHEAT_OFF -> preheat(status, expected = false)

        CommandKey.Static.TRUNK_OPEN -> trunk(status, expected = true)
        CommandKey.Static.TRUNK_CLOSE -> trunk(status, expected = false)

        CommandKey.Static.WINDOW_VENT -> window(status, expected = true)
        // 半开同样是"有开窗证据"：车端只回报 0/1，不分档位，不能用百分比精确比对。
        CommandKey.Static.WINDOW_HALF -> window(status, expected = true)
        CommandKey.Static.WINDOW_CLOSE -> window(status, expected = false)

        CommandKey.Static.SENTRY_ON -> sentry(status, expected = true)
        CommandKey.Static.SENTRY_OFF -> sentry(status, expected = false)

        CommandKey.Static.CHARGE_START -> charging(status, expected = true)
        CommandKey.Static.CHARGE_STOP -> charging(status, expected = false)

        // 鸣笛是瞬时动作、充电枪解锁不一定上报：这两类永远等不到"状态证据"。
        CommandKey.Static.HONK,
        CommandKey.Static.CHARGE_GUN_UNLOCK -> ControlVerdict.UNOBSERVABLE

        // 旧版本留下、当前指令表不认识的指令：没有任何可对照字段。
        is CommandKey.Legacy -> ControlVerdict.UNOBSERVABLE
    }

    /**
     * 给一条 UNCERTAIN 指令算出新状态；`null` 表示"还不到下结论的时候，继续等"。
     *
     * @param issuedAtMs 开始下发的时刻（老行没有这个字段时由调用方退回 `createdAt`）
     * @param capturedAtMs 车况快照的采集时刻
     */
    fun resolve(
        commandLabel: String,
        issuedAtMs: Long,
        status: VehicleStatus,
        nowMs: Long,
        windowMs: Long = ADJUDICATION_WINDOW_MS,
        unobservableTerminal: String = ControlQueueStatus.UNVERIFIED,
        preState: String? = null,
        preStateSource: String? = ControlPreStateSource.RAW,
    ): String? {
        // 墙钟回拨到 issuedAt 之前：这行不可能再靠“未来”的遥测裁决，立即按到期收口，
        // 否则它会一直占着 activeCount，把后续控车全部挡死。
        val expired = nowMs < issuedAtMs || nowMs - issuedAtMs >= windowMs
        // 没有服务端采集时间时，capturedAtMs 只是请求完成的本机墙钟；它天然晚于 issuedAt，
        // 却证明不了 payload 是下发之后采集的。这种快照不能参与因果裁决，只能继续等或到期收口。
        if (!status.hasServerCapturedAt) {
            return if (expired) unobservableTerminal else null
        }
        // 快照比指令还旧：它描述的是指令之前的世界，无论内容如何都不能用来裁决。
        // 但窗口已经耗尽时不能继续无限等下一份"晚于指令"的遥测——车可能一直离线，
        // 否则 activeCount 会永久占住，所有控车都被一条无法证明的旧指令挡死。
        if (status.capturedAtMs < issuedAtMs) {
            return if (expired) unobservableTerminal else null
        }

        // label 是从队列行里读出来的字符串，只在这里解析一次身份，后面都走类型。
        val key = CommandKey.parse(commandLabel)
        val verdict = verdict(key, status)
        // 只有“原始遥测里明确是相反状态”才算因果证据；来源 UNKNOWN 的历史行
        // 即使 preState 字符串是 MISMATCH，也不能拿它证明这次指令造成了变化。
        val causalEvidence = preState == ControlPreState.MISMATCH &&
            preStateSource == ControlPreStateSource.RAW
        return when (verdict) {
            ControlVerdict.MATCH ->
                // 下发前已是目标状态，或没有下发前证据：只能说明"现在符合"，不能说明"这次执行了"。
                if (causalEvidence) {
                    ControlQueueStatus.EXECUTED
                } else if (expired) {
                    ControlQueueStatus.UNVERIFIED
                } else {
                    null
                }

            // 窗口内先不判：遥测滞后是常态，催得越急越容易把"还没到"误判成"失败"。
            ControlVerdict.MISMATCH -> if (expired) {
                when {
                    !causalEvidence -> ControlQueueStatus.UNVERIFIED
                    // 后备箱/车窗是瞬态动作：开成功后用户手动关上、关成功后用户手动打开，
                    // 10 分钟后遥测同样是 MISMATCH，但这不能证明指令没生效。
                    isTransient(key) -> ControlQueueStatus.UNVERIFIED
                    else -> ControlQueueStatus.FAILED
                }
            } else {
                null
            }

            // 没有任何证据：窗口耗尽是唯一的下结论时机，且只能"结案"，不能声称成功。
            ControlVerdict.UNOBSERVABLE -> if (expired) unobservableTerminal else null
        }
    }

    /**
     * 裁决"已发出、未确认执行"的指令。
     *
     * 与 [resolve] 的唯一区别：没有可对照遥测时落 [ControlQueueStatus.UNVERIFIED]，
     * 而不是 `FAILED`。前者是"无法证明"，后者是"证明没生效"，对用户是两种话。
     */
    fun resolveSentUnconfirmed(
        commandLabel: String,
        issuedAtMs: Long,
        status: VehicleStatus,
        nowMs: Long,
        windowMs: Long = ADJUDICATION_WINDOW_MS,
        preState: String? = null,
        preStateSource: String? = ControlPreStateSource.RAW,
    ): String? = resolve(
        commandLabel = commandLabel,
        issuedAtMs = issuedAtMs,
        status = status,
        nowMs = nowMs,
        windowMs = windowMs,
        unobservableTerminal = ControlQueueStatus.UNVERIFIED,
        preState = preState,
        preStateSource = preStateSource,
    )

    /** 入队时计算并持久化的“下发前状态”。 */
    fun preStateOf(commandLabel: String, status: VehicleStatus): String =
        ControlPreState.of(verdict(commandLabel, status))

    /** 计算一条队列行的裁决起点：优先用真正开始下发的时间。 */
    fun issuedAtOf(row: PendingControlCommand): Long = row.startedAtMs ?: row.createdAt

    private fun locked(status: VehicleStatus, expected: Boolean): ControlVerdict =
        when (status.locked) {
            null -> ControlVerdict.UNOBSERVABLE
            expected -> ControlVerdict.MATCH
            else -> ControlVerdict.MISMATCH
        }

    private fun ac(status: VehicleStatus, expected: Boolean): ControlVerdict =
        compare(StatusMapper.acOn(status.signals), expected)

    private fun trunk(status: VehicleStatus, expected: Boolean): ControlVerdict =
        compare(StatusMapper.trunkOpen(status.signals), expected)

    private fun defrost(status: VehicleStatus, expected: Boolean): ControlVerdict =
        compare(StatusMapper.parseBool(status.signals["windshieldDefrost"]), expected)

    /** 遮阳帘开度 0..100：只问"有没有打开"，不问开到几成。 */
    private fun sunshade(status: VehicleStatus, expected: Boolean): ControlVerdict {
        val opening = status.signals["roofOpening"]?.trim()?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it in 0.0..100.0 }
            ?: return ControlVerdict.UNOBSERVABLE
        return if ((opening > 0.0) == expected) ControlVerdict.MATCH else ControlVerdict.MISMATCH
    }

    /** 电池预热运行位：4 = 预热中，其它值是"没在预热"（0/缺失要分开：缺失不算证据）。 */
    private fun preheat(status: VehicleStatus, expected: Boolean): ControlVerdict {
        val raw = status.signals["batteryThermalRequest"]?.trim()
        val running = raw?.toIntOrNull() ?: return ControlVerdict.UNOBSERVABLE
        return if ((running == 4) == expected) ControlVerdict.MATCH else ControlVerdict.MISMATCH
    }

    private fun sentry(status: VehicleStatus, expected: Boolean): ControlVerdict =
        compare(status.sentryOn, expected)

    private fun window(status: VehicleStatus, expected: Boolean): ControlVerdict {
        // 部分闭窗信号不能证明“全关”，但任意一个开窗信号足以证明“没全关”。
        // 三态由 StatusMapper.windowOpen 统一处理，缺失时返回 UNOBSERVABLE。
        val actual = StatusMapper.windowOpen(status.signals) ?: return ControlVerdict.UNOBSERVABLE
        return compare(actual, expected)
    }

    private fun charging(status: VehicleStatus, expected: Boolean): ControlVerdict {
        // -1/新协议值不是“没在充电”的证据：未知枚举既不能判“已开始”，也不能判“已停止”。
        if (!ChargeState.isKnown(status.chargeState)) return ControlVerdict.UNOBSERVABLE
        return compare(status.isCharging, expected)
    }

    private fun compare(actual: Boolean?, expected: Boolean): ControlVerdict = when {
        actual == null -> ControlVerdict.UNOBSERVABLE
        actual == expected -> ControlVerdict.MATCH
        else -> ControlVerdict.MISMATCH
    }
}
