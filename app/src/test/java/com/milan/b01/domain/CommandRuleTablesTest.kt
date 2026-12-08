package com.milan.b01.domain

import com.milan.b01.data.ChargeState
import com.milan.b01.data.ControlCommandTtl
import com.milan.b01.data.ControlEffects
import com.milan.b01.data.OptimisticSignals
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ClimateMode
import com.milan.b01.protocol.ClimateSpec
import com.milan.b01.protocol.CommandKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 规则表的**总表约束**：这几张表以前都是按中文 label 字符串 `when` + `else` 兜底，
 * 漏写一条只会静默退化成"不可观测/默认窗口/不改信号"，没有任何编译或运行期提示。
 *
 * 现在表体改成对 [CommandKey] 的穷举 `when`（漏写会编译失败），本文件补上**语义**断言：
 * 编译只保证"每条都有分支"，不保证"每条分支都对"。两者一起才封住新增指令的漏改。
 */
class CommandRuleTablesTest {

    private val allStatic = CommandKey.Static.entries.toList()

    @Test
    fun `every static command has an adjudication rule`() {
        // 车端把所有相关字段都上报一遍：此时"不可观测"只可能来自"这条指令本身没有对照字段"，
        // 不可能来自"这一帧没上报"。于是失败时能直接指出是哪条指令漏了规则。
        val unobservable = allStatic.filter {
            ControlAdjudication.verdict(it, fullCar()) == ControlVerdict.UNOBSERVABLE
        }
        assertEquals(
            setOf(CommandKey.Static.HONK, CommandKey.Static.CHARGE_GUN_UNLOCK),
            unobservable.toSet(),
        )
    }

    @Test
    fun `no static command falls into the default ttl window by accident`() {
        val ttl = allStatic.associateWith { ControlCommandTtl.ttlMs(it) }
        val known = setOf(
            ControlCommandTtl.SENSITIVE_TTL_MS,
            ControlCommandTtl.SAFE_DIRECTION_TTL_MS,
            ControlCommandTtl.CLIMATE_TTL_MS,
            ControlCommandTtl.DEFAULT_TTL_MS,
        )
        ttl.forEach { (key, value) ->
            assertTrue("$key 的 TTL $value 不属于任何已知档位", value in known)
        }
        // 会开门/开窗/降低防护的动作必须是 2 分钟：离线补发半个多小时前的"解锁"是安全事故。
        listOf(
            CommandKey.Static.UNLOCK,
            CommandKey.Static.TRUNK_OPEN,
            CommandKey.Static.WINDOW_VENT,
            CommandKey.Static.CHARGE_GUN_UNLOCK,
            CommandKey.Static.SENTRY_OFF,
        ).forEach { assertEquals(it.toString(), ControlCommandTtl.SENSITIVE_TTL_MS, ttl[it]) }
        assertEquals(ControlCommandTtl.SAFE_DIRECTION_TTL_MS, ttl[CommandKey.Static.LOCK])
        assertEquals(ControlCommandTtl.CLIMATE_TTL_MS, ttl[CommandKey.Static.AC_ON])
    }

    @Test
    fun `every optimistic effect flips a snapshot field or is intentionally field-less`() {
        allStatic.forEach { key ->
            val effect = ControlEffects.of(key)
            if (effect != null) {
                assertTrue("$key 建了 effect 却没有可写字段", effect.hasSnapshotField)
            }
        }
        // 没有展示字段的：遮阳帘/电池预热只走 signals，鸣笛/充电枪解锁是瞬间动作。
        listOf(
            CommandKey.Static.SHADE_OPEN,
            CommandKey.Static.SHADE_CLOSE,
            CommandKey.Static.BATTERY_PREHEAT_ON,
            CommandKey.Static.BATTERY_PREHEAT_OFF,
            CommandKey.Static.HONK,
            CommandKey.Static.CHARGE_GUN_UNLOCK,
        ).forEach { assertNull("$it 不该有展示字段 effect", ControlEffects.of(it)) }
    }

    @Test
    fun `charge effects carry the mirrored charge state`() {
        val start = requireNotNull(ControlEffects.of(CommandKey.Static.CHARGE_START))
        assertEquals(true, start.charging)
        assertEquals(ChargeState.CHARGING, start.chargeState)
        val stop = requireNotNull(ControlEffects.of(CommandKey.Static.CHARGE_STOP))
        assertEquals(false, stop.charging)
        assertEquals(ChargeState.IDLE, stop.chargeState)
        assertEquals(false, requireNotNull(ControlEffects.of(CommandKey.Static.UNLOCK)).locked)
        assertEquals(true, requireNotNull(ControlEffects.of(CommandKey.Static.LOCK)).locked)
    }

    @Test
    fun `only the two unobservable commands skip the signal patch`() {
        val silent = allStatic.filter { OptimisticSignals.of(it) == null }
        assertEquals(
            setOf(CommandKey.Static.HONK, CommandKey.Static.CHARGE_GUN_UNLOCK),
            silent.toSet(),
        )
    }

    @Test
    fun `window vent and close write both status and percentage`() {
        val vent = requireNotNull(OptimisticSignals.of(CommandKey.Static.WINDOW_VENT))
        assertEquals("1", vent["driverWindowStatus"])
        assertEquals("15", vent["leftFrontWindowPercent"])
        // 全关必须把百分比一并写 0：残留的 15% 会让“已关闭”被判成还开着。
        val closed = requireNotNull(OptimisticSignals.of(CommandKey.Static.WINDOW_CLOSE))
        assertEquals("0", closed["driverWindowStatus"])
        assertEquals("0", closed["leftFrontWindowPercent"])
    }

    @Test
    fun `exact climate patch writes the chosen setpoint`() {
        val spec = ClimateSpec(temperatureC = 24, fanLevel = 2, mode = ClimateMode.HEAT)
        val patch = requireNotNull(OptimisticSignals.of(CommandKey.Climate(spec)))
        assertEquals("24", patch["acSetting"])
        assertEquals("2", patch["acAirVolume"])
        assertEquals("hot", patch["climateMode"])
        assertEquals("manual", patch["acOperateMode"])
        assertEquals("in", patch["recirculationMode"])
    }

    @Test
    fun `unknown legacy label degrades to no rules instead of crashing`() {
        // 旧版本队列里可能存着当前指令表不认识的 label：解析成 Legacy 后必须走保守分支。
        val legacy = "不存在的指令"
        assertEquals(ControlVerdict.UNOBSERVABLE, ControlAdjudication.verdict(legacy, car()))
        assertEquals(ControlCommandTtl.DEFAULT_TTL_MS, ControlCommandTtl.ttlMs(legacy))
        assertNull(ControlEffects.of(legacy))
        assertNull(OptimisticSignals.of(CommandKey.parse(legacy)))
    }

    private fun car() = vehicle(
        locked = null,
        chargeState = null,
        signals = emptyMap(),
    )

    /** 全部字段都上报为"开启/运行中"的车况，用于验证每条指令都能拿到对照结果。 */
    private fun fullCar() = vehicle(
        locked = true,
        chargeState = ChargeState.CHARGING,
        signals = buildMap {
            put("driverDoorLockStatus", "1")
            listOf(
                "driverWindowStatus",
                "rightFrontWindowStatus",
                "leftRearWindowStatus",
                "rightRearWindowStatus",
            ).forEach { put(it, "1") }
            listOf(
                "leftFrontWindowPercent",
                "rightFrontWindowPercent",
                "leftRearWindowPercent",
                "rightRearWindowPercent",
            ).forEach { put(it, "15") }
            put("sentryMode", "1")
            put("acSwitch", "1")
            put("windshieldDefrost", "1")
            put("roofOpening", "100")
            put("batteryThermalRequest", "4")
            put("bbcmBackDoorStatus", "1")
        },
    )

    private fun vehicle(
        locked: Boolean?,
        chargeState: Int?,
        signals: Map<String, String>,
    ) = VehicleStatus(
        vin = "VIN-TEST",
        capturedAtMs = 2_000L,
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
