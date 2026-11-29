package com.milan.b01.domain

import com.milan.b01.data.CapturedAtSource
import com.milan.b01.data.ControlCommandTtl
import com.milan.b01.data.ControlPreStateSource
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 裁决规则表：每条断言对应一种"取消之后车到底做了没有"的现实情形。
 *
 * 纯 JVM 测试（没有 Robolectric）：这里要验证的是**判断逻辑**，不是 Android 行为。
 * 把规则从 Worker / Room / SharedPreferences 里剥出来之后，这些边界才可能被逐一枚举——
 * 之前这些分支全埋在一个 catch 块里，只能靠真机点取消来碰运气验证。
 */
class ControlAdjudicationTest {

    // ---------- 遥测对照 ----------

    @Test
    fun `lock command matches only when telemetry says locked`() {
        assertEquals(ControlVerdict.MATCH, ControlAdjudication.verdict("上锁", car(locked = true)))
        assertEquals(ControlVerdict.MISMATCH, ControlAdjudication.verdict("上锁", car(locked = false)))
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("上锁", car(locked = null)))

        assertEquals(ControlVerdict.MATCH, ControlAdjudication.verdict("解锁", car(locked = false)))
        assertEquals(ControlVerdict.MISMATCH, ControlAdjudication.verdict("解锁", car(locked = true)))
    }

    @Test
    fun `defrost reads windshieldDefrost not acSwitch`() {
        // 空调在跑但没开除霜：除霜不能算成功——两个是不同的事实。
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict(
                "前挡除霜",
                car(signals = mapOf("acSwitch" to "1", "windshieldDefrost" to "0")),
            ),
        )
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("前挡除霜", car(signals = mapOf("windshieldDefrost" to "1"))),
        )
        // 只有 acSwitch、没有除霜位：没有证据，不能推断。
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("前挡除霜", car(signals = mapOf("acSwitch" to "1"))),
        )
    }

    @Test
    fun `air refresh is judged by acSwitch only`() {
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("换气除味", car(signals = mapOf("acSwitch" to "1"))),
        )
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict("换气除味", car(signals = mapOf("acSwitch" to "0"))),
        )
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("换气除味", car()))
    }

    @Test
    fun `charging commands read chargeState not the charging flag`() {
        // 1 = 充电中；2 = 已充满，两者对"开始充电"分别是成功与失败。
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("开始充电", car(chargeState = 1)),
        )
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict("开始充电", car(chargeState = 2)),
        )
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("停止充电", car(chargeState = 2)),
        )
        // 没上报 chargeState（null）时不能用 false 冒充"没在充电"。
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("开始充电", car(chargeState = null)),
        )
        // 没见过的协议值（如 -1/99）同样不是"没在充电"的证据。
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("停止充电", car(chargeState = -1)),
        )
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("开始充电", car(chargeState = 99)),
        )
    }

    @Test
    fun `trunk and climate need an explicit signal`() {
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("开后备箱", car(signals = mapOf("bbcmBackDoorStatus" to "1"))),
        )
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict("开后备箱", car(signals = mapOf("bbcmBackDoorStatus" to "0"))),
        )
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("开后备箱", car()),
        )
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("开空调", car(signals = mapOf("acSwitch" to "1"))),
        )
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("关空调", car(signals = mapOf("acSwitch" to "0"))),
        )
    }

    @Test
    fun `window close is only provable when all four window signals report closed`() {
        // 四扇窗都报 0：关闭是**证据**。
        val closed = car(
            signals = mapOf(
                "driverWindowStatus" to "0",
                "rightFrontWindowStatus" to "0",
                "leftRearWindowStatus" to "0",
                "rightRearWindowStatus" to "0",
            ),
        )
        assertEquals(ControlVerdict.MATCH, ControlAdjudication.verdict("车窗全关", closed))

        // 只报一扇窗关闭、其余缺失：没有“全关”的证据，不能当 MATCH。
        val partial = car(signals = mapOf("driverWindowStatus" to "0"))
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("车窗全关", partial))

        // 完全没上报车窗：windowOpen 同样是 null，不能拿默认值当证据。
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("车窗全关", car()))

        // 任意一扇窗报开，就足以证明“没全关”，也足以证明“通风”和“半开”。
        // 车端只有 0/1，不报开度档位，所以半开也只能按“有开窗证据”裁决。
        val ventilating = car(signals = mapOf("driverWindowStatus" to "1"))
        assertEquals(ControlVerdict.MATCH, ControlAdjudication.verdict("车窗通风", ventilating))
        assertEquals(ControlVerdict.MATCH, ControlAdjudication.verdict("车窗半开", ventilating))
        assertEquals(ControlVerdict.MISMATCH, ControlAdjudication.verdict("车窗全关", ventilating))
    }

    @Test
    fun `commands with no telemetry are never provable`() {
        val everything = car(
            locked = true,
            chargeState = 1,
            signals = mapOf(
                "bbcmBackDoorStatus" to "1",
                "acSwitch" to "1",
                "sentryMode" to "1",
                "driverWindowStatus" to "1",
            ),
        )
        // 鸣笛是瞬时动作，充电枪解锁不一定上报：状态再全也证明不了这两条。
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("鸣笛寻车", everything))
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("解锁充电枪", everything))
    }

    // ---------- 时间门控 ----------

    @Test
    fun `a snapshot older than the command is never used`() {
        val issuedAt = 1_000L
        // 快照采集于指令之前：里面的"已上锁"是上一条指令的结果，与本条无关。
        val stale = car(atMs = 900L, locked = true)
        assertNull(
            ControlAdjudication.resolve("上锁", issuedAt, stale, nowMs = issuedAt + 60_000),
        )
    }

    @Test
    fun `stale snapshot after the window closes as unverified instead of waiting forever`() {
        // 车一直离线时，最后一份遥测可能永远早于指令。窗口耗尽后必须结案，
        // 否则队列 activeCount 永久占住，所有后续控车都会被一条无法证明的旧指令挡住。
        val issuedAt = 1_000L
        val windowMs = 10 * 60_000L
        val stale = car(atMs = 900L, locked = true)
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                commandLabel = "上锁",
                issuedAtMs = issuedAt,
                status = stale,
                nowMs = issuedAt + windowMs + 1,
                windowMs = windowMs,
            ),
        )
    }

    @Test
    fun `match resolves immediately, mismatch waits for the window`() {
        val issuedAt = 1_000L
        val matched = car(atMs = 2_000L, locked = true)
        assertEquals(
            ControlQueueStatus.EXECUTED,
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                matched,
                nowMs = issuedAt + 30_000,
                preState = ControlPreState.MISMATCH,
            ),
        )

        // 车端遥测本来就慢几十秒：窗口内"还没变"不能判失败。
        val notYet = car(atMs = 2_000L, locked = false)
        assertNull(
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                notYet,
                nowMs = issuedAt + 60_000,
                preState = ControlPreState.MISMATCH,
            ),
        )
        // 超过 10 分钟仍然没变：这才叫失败。
        assertEquals(
            ControlQueueStatus.FAILED,
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                notYet,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `unknown prestate source is never causal evidence`() {
        val issuedAt = 1_000L
        val matched = car(atMs = 2_000L, locked = true)

        // 老行或镜像缺失时 preState 字符串可能仍是 MISMATCH，但来源 UNKNOWN：
        // 只能说明“现在符合”，不能说明这次指令造成了变化。
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                matched,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MISMATCH,
                preStateSource = ControlPreStateSource.UNKNOWN,
            ),
        )
    }

    @Test
    fun `pre-existing target state cannot be attributed to this command`() {
        val issuedAt = 1_000L
        val matched = car(atMs = 2_000L, locked = true)

        // 下发前已经是“已上锁”：之后的“已上锁”可能只是原来的状态，不能判 EXECUTED。
        assertNull(
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                matched,
                nowMs = issuedAt + 30_000,
                preState = ControlPreState.MATCH,
            ),
        )
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                matched,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MATCH,
            ),
        )
    }

    @Test
    fun `unobservable commands close as unverified once the window expires`() {
        val issuedAt = 1_000L
        val status = car(atMs = 2_000L)
        assertNull(ControlAdjudication.resolve("鸣笛寻车", issuedAt, status, nowMs = issuedAt + 60_000))
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                "鸣笛寻车",
                issuedAt,
                status,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS + 1,
            ),
        )
    }

    @Test
    fun `window is measured from the start of execution, not from enqueue`() {
        // 入队很早（被 Doze 压了半小时）但刚开始执行：窗口不该已经耗尽。
        val row = com.milan.b01.data.PendingControlCommand(
            id = 1,
            commandType = "上锁",
            vehicleId = "VIN",
            createdAt = 1_000L,
            status = ControlQueueStatus.UNCERTAIN,
            retryCount = 0,
            startedAtMs = 31_000L,
            expiresAtMs = ControlCommandTtl.expiresAt("上锁", 1_000L),
        )
        assertEquals(31_000L, ControlAdjudication.issuedAtOf(row))
    }

    // ---------- 已发出、未确认 ----------

    @Test
    fun `sent but unconfirmed resolves executed when telemetry matches`() {
        val issuedAt = 1_000L
        val matched = car(atMs = 2_000L, locked = true)

        assertEquals(
            ControlQueueStatus.EXECUTED,
            ControlAdjudication.resolveSentUnconfirmed(
                "上锁",
                issuedAt,
                matched,
                nowMs = issuedAt + 30_000,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `sent but unconfirmed waits inside the window on mismatch`() {
        val issuedAt = 1_000L
        val unchanged = car(atMs = 2_000L, locked = false)

        assertNull(
            ControlAdjudication.resolveSentUnconfirmed(
                "上锁",
                issuedAt,
                unchanged,
                nowMs = issuedAt + 60_000,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `transient trunk and window mismatch close unverified after the window`() {
        val issuedAt = 1_000L
        val trunkClosed = car(atMs = 2_000L, signals = mapOf("bbcmBackDoorStatus" to "0"))
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                "开后备箱",
                issuedAt,
                trunkClosed,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MISMATCH,
            ),
        )

        val windowOpen = car(
            atMs = 2_000L,
            signals = mapOf("driverWindowStatus" to "1"),
        )
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                "车窗全关",
                issuedAt,
                windowOpen,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `latching lock mismatch still closes failed after the window`() {
        val issuedAt = 1_000L
        val notYet = car(atMs = 2_000L, locked = false)
        assertEquals(
            ControlQueueStatus.FAILED,
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                notYet,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `sent but unconfirmed closes failed after the window on mismatch`() {
        val issuedAt = 1_000L
        val unchanged = car(atMs = 2_000L, locked = false)

        assertEquals(
            ControlQueueStatus.FAILED,
            ControlAdjudication.resolveSentUnconfirmed(
                "上锁",
                issuedAt,
                unchanged,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `unobservable sent command closes unverified not failed`() {
        val issuedAt = 1_000L

        // 窗口内仍然等：鸣笛可能真的响了，只是没有状态回报。
        assertNull(
            ControlAdjudication.resolveSentUnconfirmed(
                "鸣笛寻车",
                issuedAt,
                car(atMs = 2_000L),
                nowMs = issuedAt + 60_000,
            ),
        )
        // 窗口耗尽：只能承认"无法确认"，不能写成"失败"。
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolveSentUnconfirmed(
                "鸣笛寻车",
                issuedAt,
                car(atMs = 2_000L),
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
            ),
        )
    }

    @Test
    fun `fallback receive time cannot prove execution even when it is newer than the command`() {
        val issuedAt = 1_000L
        val status = car(atMs = 5_000L, locked = true)
            .copy(capturedAtSource = CapturedAtSource.RECEIVE_TIME_FALLBACK)

        // 请求完成时间天然晚于下发，但它不是车端采集时间：不能判执行成功。
        assertNull(
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                status,
                nowMs = issuedAt + 60_000,
                preState = ControlPreState.MISMATCH,
            ),
        )
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                "上锁",
                issuedAt,
                status,
                nowMs = issuedAt + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `sunshade is judged by any opening above zero`() {
        // 车端回报的是百分比，不是开关量：开到 35% 也算“开了”，不要求正好 100。
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("开遮阳帘", car(signals = mapOf("roofOpening" to "35"))),
        )
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict("关遮阳帘", car(signals = mapOf("roofOpening" to "35"))),
        )
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("关遮阳帘", car(signals = mapOf("roofOpening" to "0"))),
        )
    }

    @Test
    fun `missing or malformed sunshade signal proves nothing`() {
        // 没有这个信号说明车型没有遮阳帘（或本轮没上报）：既不能算开也不能算关。
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("开遮阳帘", car()))
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("开遮阳帘", car(signals = mapOf("roofOpening" to "undefined"))),
        )
        // 越界值不当成“开着”：1724 的合法域是 0..100。
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("关遮阳帘", car(signals = mapOf("roofOpening" to "120"))),
        )
    }

    @Test
    fun `battery preheat only counts the running code four`() {
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("开电池预热", car(signals = mapOf("batteryThermalRequest" to "4"))),
        )
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict("开电池预热", car(signals = mapOf("batteryThermalRequest" to "0"))),
        )
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("关电池预热", car(signals = mapOf("batteryThermalRequest" to "0"))),
        )
        // 缺失不是 0：没有请求位就没有证据，不能反过来当成“已关闭”。
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict("关电池预热", car()))
    }

    private fun car(
        atMs: Long = 2_000L,
        locked: Boolean? = null,
        chargeState: Int? = null,
        signals: Map<String, String> = emptyMap(),
    ) = VehicleStatus(
        vin = "VIN-TEST",
        capturedAtMs = atMs,
        soc = 55.0,
        rangeKm = 300.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = locked,
        chargeState = chargeState,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = listOf(null, null, null, null),
        latitude = null,
        longitude = null,
        signals = signals,
    )
}
