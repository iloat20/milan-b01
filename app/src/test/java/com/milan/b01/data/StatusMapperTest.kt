package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 信号表解码 + 状态映射：胎压单位、充电判定、地理位置。org.json 由 Robolectric 提供真实实现。 */
@RunWith(RobolectricTestRunner::class)
class StatusMapperTest {

    @Test
    fun `window states read each window separately`() {
        val windows = StatusMapper.windowStates(
            mapOf(
                "driverWindowStatus" to "0",
                "rightFrontWindowStatus" to "1",
                "leftRearWindowPercent" to "30%",
                "rightRearWindowStatus" to "closing",
            ),
        )

        assertEquals(listOf("左前", "右前", "左后", "右后"), windows.map { it.label })
        // 状态键 0 → 关；1 → 开
        assertEquals("关", windows[0].stateLabel)
        assertEquals("开", windows[1].stateLabel)
        // 只有百分比时按百分比说；带 % 号也能解析
        assertEquals("开 30%", windows[2].stateLabel)
        assertEquals(30.0, windows[2].percent!!, 0.001)
        // closing 是"正在关"的过渡态，不是"已经关好"
        assertEquals("正在关", windows[3].stateLabel)
        // 一个窗位都没有信号时不能凭空补"关"
        assertEquals("未上报", StatusMapper.windowStates(emptyMap()).first().stateLabel)
    }

    @Test
    fun `optimistic status flips fields the home icon reads`() {
        val lockedCharging = StatusMapper.map(
            vin = "VIN",
            capturedAtMs = 0L,
            signals = mapOf("driverDoorLockStatus" to "1", "chargeState" to "1"),
        )

        // 首页锁图标读 status.locked，不读 signals；只补 signals 会留下"点了解锁图标不变"。
        val unlocked = StatusOptimism.applyTo(lockedCharging, "解锁")
        assertEquals(false, unlocked.locked)
        assertEquals("0", unlocked.signals["driverDoorLockStatus"])
        assertTrue(unlocked.isCharging)

        val stopped = StatusOptimism.applyTo(lockedCharging, "停止充电")
        assertFalse(stopped.isCharging)
        assertEquals(ChargeState.IDLE, stopped.chargeState)
    }

    @Test
    fun `half open writes fifty percent and stays open`() {
        val signals = StatusMapper.optimisticSignals(emptyMap(), "车窗半开")

        // 2 留缝微开写 15%，5 半开写 50%；两者都算“有开窗证据”。
        assertEquals("50", signals["leftFrontWindowPercent"])
        assertEquals("1", signals["driverWindowStatus"])
        val status = StatusMapper.map("VIN", 0L, signals)
        assertEquals(true, status.windowOpen)
        assertEquals("开 50%", status.windows.first().stateLabel)

        val vent = StatusMapper.optimisticSignals(emptyMap(), "车窗通风")
        assertEquals("15", vent["leftFrontWindowPercent"])
    }

    @Test
    fun `vent purge optimistic patch uses symbolic climate values`() {
        val signals = StatusMapper.optimisticSignals(emptyMap(), "换气除味")

        // 乐观补丁必须写 climate() 认的命名值：写数字 "0" 会让循环/模式在
        // 乐观窗口里全变成“未知”，和随后刷到的真实遥测对不上。
        assertEquals("1", signals["acSwitch"])
        assertEquals("out", signals["recirculationMode"])
        assertEquals("nohotcold", signals["climateMode"])

        assertEquals(true, StatusMapper.acOn(signals))
        val status = StatusMapper.map("VIN", 0L, signals)
        assertEquals("通风", StatusMapper.climate(status.signals).thermalLabel)
        assertEquals("外循环", StatusMapper.climate(status.signals).recirculationLabel)
        assertEquals("通风", StatusMapper.climate(signals).thermalLabel)
        assertEquals("外循环", StatusMapper.climate(signals).recirculationLabel)
    }

    @Test
    fun `interior temp tolerates unit suffixes and rejects placeholder values`() {
        fun temp(raw: String?): Double? = StatusMapper.map(
            vin = "V",
            capturedAtMs = 0L,
            signals = raw?.let { mapOf("interiorTemp" to it) } ?: emptyMap(),
        ).insideTempC

        // 正常数值 / 带单位 / 带度数符号 / 负温 / 小数逗号
        assertEquals(24.5, temp("24.5")!!, 0.001)
        assertEquals(24.5, temp("24.5℃")!!, 0.001)
        assertEquals(24.5, temp("24.5 °C")!!, 0.001)
        assertEquals(24.5, temp("24,5")!!, 0.001)
        assertEquals(-3.2, temp("-3.2°C")!!, 0.001)
        // 无效占位与空值一律"未上报"，不能画成一个离谱的温度
        assertNull(temp(null))
        assertNull(temp(""))
        assertNull(temp("999"))
        assertNull(temp("--"))
    }

    @Test
    fun `decode maps numeric ids and keeps named keys`() {
        val json = org.json.JSONObject()
            .put("2", "115.810761")
            .put("3", "25.589074")
            .put("soc", "38")
            .put("preciseSoc", "38.1")
            .put("totalMileage", "6101")

        val decoded = SignalTable.decode(json)

        assertEquals("115.810761", decoded["longitude"])
        assertEquals("25.589074", decoded["latitude"])
        assertEquals("38", decoded["soc"])
        assertEquals("6101", decoded["totalMileage"])
    }

    @Test
    fun `decode accepts the already parsed signal map without a json round trip`() {
        val decoded = SignalTable.decode(
            linkedMapOf(
                "1204" to "38",
                "2" to "115.810761",
                "3" to "25.589074",
                "totalMileage" to "6101",
            ),
        )

        assertEquals("38", decoded["soc"])
        assertEquals("115.810761", decoded["longitude"])
        assertEquals("25.589074", decoded["latitude"])
        assertEquals("6101", decoded["totalMileage"])
    }

    @Test
    fun `decode keeps unmapped numeric signals for diagnostics`() {
        val json = org.json.JSONObject()
            .put("1182", "12")
            .put("100017", "68")
            .put("999999", "1")

        val decoded = SignalTable.decode(json)

        assertEquals("12", decoded["minBatteryTemp"])
        // 未登记的数字 ID 不能丢：SOH/循环/单体温度如果真在 payload 里，
        // 要先能在“原始信号”里看到，才谈得上补映射。
        assertEquals("68", decoded["100017"])
        assertEquals("1", decoded["999999"])
    }

    @Test
    fun `pressure above ten is treated as kpa`() {
        assertEquals(2.5, StatusMapper.normalisePressure(250.0)!!, 0.001)
        assertEquals(2.51, StatusMapper.normalisePressure(2.51)!!, 0.001)
        assertNull(StatusMapper.normalisePressure(null))
        assertNull(StatusMapper.normalisePressure(Double.NaN))
        assertNull(StatusMapper.normalisePressure(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `map builds status with charging flag`() {
        val signals = mapOf(
            "soc" to "38",
            "preciseSoc" to "38.1",
            "expectedMileage" to "193",
            "totalMileage" to "6101",
            "chargeState" to "1",
            "chargeRemainTime" to "405",
            "driverDoorLockStatus" to "1",
            "gearStatus" to "0",
            "leftFrontTirePressure" to "250",
            "rightFrontTirePressure" to "251",
            "leftRearTirePressure" to "266",
            "rightRearTirePressure" to "261",
        )

        val status = StatusMapper.map("LLNC0A1B2CD000000", 1_700_000_000_000L, signals)

        assertEquals(38.0, status.soc!!, 0.001)
        assertEquals(193.0, status.rangeKm!!, 0.001)
        assertEquals(6101.0, status.odometerKm!!, 0.001)
        assertEquals(405.0, status.chargeRemainMinutes!!, 0.001)
        assertTrue(status.isCharging)
        assertEquals(true, status.locked)
        // 原始值 250/251/266/261 为 kPa，映射后应按 bar 展示，但 StatusMapper 保留原值由界面换算。
        assertEquals(listOf(250.0, 251.0, 266.0, 261.0), status.tyrePressures)
    }

    @Test
    fun `non finite numeric signals are treated as missing`() {
        val status = StatusMapper.map(
            "VIN",
            1L,
            mapOf(
                "soc" to "NaN",
                "expectedMileage" to "Infinity",
                "chargeState" to "NaN",
                "totalMileage" to "-Infinity",
            ),
        )
        assertNull(status.soc)
        assertNull(status.rangeKm)
        assertNull(status.chargeState)
        assertNull(status.odometerKm)
        // 未知充电状态不能因为 NaN.toInt() 被当成 0（未充电）。
        assertEquals("状态未知", status.chargeLabel)
    }

    /** 首屏用镜像快照拼车况：SOC/续航/门锁和明细（胎压/温度/档位/总里程）都要能直接用。 */
    @Test
    fun `fromSnapshot keeps every cached detail the home screen paints first`() {
        val snapshot = StatusSnapshot(
            soc = 62,
            rangeKm = 438,
            locked = false,
            acOn = true,
            trunkOpen = true,
            windowOpen = true,
            chargeState = 0,
            updatedAtMs = 1_700_000_000_000L,
            odometerKm = 6105.0,
            insideTempC = 24.5,
            gear = "D",
            tyrePressures = listOf(2.5, 2.51, 2.66, null),
            chargeRemainMinutes = 405.0,
            speedKmh = 0.0,
        )

        val status = StatusMapper.fromSnapshot(snapshot, "LLNC0A1B2CD000000")

        assertEquals("LLNC0A1B2CD000000", status.vin)
        assertEquals(1_700_000_000_000L, status.capturedAtMs)
        assertEquals(62.0, status.soc!!, 0.001)
        assertEquals(438.0, status.rangeKm!!, 0.001)
        assertEquals(6105.0, status.odometerKm!!, 0.001)
        assertEquals(24.5, status.insideTempC!!, 0.001)
        assertEquals("D", status.gear)
        assertEquals(listOf(2.5, 2.51, 2.66, null), status.tyrePressures)
        assertEquals(false, status.locked)
        assertEquals(true, status.windowOpen)
        assertEquals(true, StatusMapper.trunkOpen(status.signals))
        assertEquals(true, StatusMapper.acOn(status.signals))
    }

    /** 写进镜像再读出来，明细不能丢：首页首帧就是靠这份缓存画出来的。 */
    @Test
    fun `mirror round trip keeps detail fields`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        StatusMirror.write(
            context,
            StatusSnapshot(
                vin = "LLNC0A1B2CD000000",
                name = "我的 B01",
                soc = 62,
                rangeKm = 438,
                charging = false,
                chargeState = 0,
                trunkOpen = true,
                locked = false,
                acOn = true,
                windowOpen = true,
                sentryOn = false,
                updatedAtMs = 1_700_000_000_000L,
                odometerKm = 6105.0,
                insideTempC = 24.5,
                gear = "D",
                tyrePressures = listOf(2.5, 2.51, 2.66, 2.61),
            ),
        )

        val read = StatusMirror.peek(context)!!

        assertEquals("LLNC0A1B2CD000000", read.vin)
        assertEquals(6105.0, read.odometerKm!!, 0.001)
        assertEquals(24.5, read.insideTempC!!, 0.001)
        assertEquals("D", read.gear)
        assertEquals(listOf(2.5, 2.51, 2.66, 2.61), read.tyrePressures)
        assertEquals(false, read.locked)
        assertEquals(true, read.acOn)
    }

    /** 只有 state=1 才算在充电：2 已充满、4 预约、6 暂停以前都被误记成充电中。 */
    @Test
    fun `partial closed window signals are unknown rather than all closed`() {
        // 只报了一个 closed 键、另外三扇窗没上报：不能把缺失当成“关着”。
        val partial = mapOf("driverWindowStatus" to "0")
        assertTrue(!StatusMapper.windowKnown(partial))
        assertNull(StatusMapper.windowOpen(partial))
    }

    @Test
    fun `one open window is positive evidence even when others are missing`() {
        val partial = mapOf(
            "driverWindowStatus" to "1",
            "rightFrontWindowStatus" to "0",
        )
        assertTrue(StatusMapper.windowOpen(partial) == true)
        assertEquals(false, StatusMapper.windowKnown(partial))
    }

    @Test
    fun `non finite window percentage is not evidence of fully closed`() {
        val partial = mapOf(
            "leftFrontWindowPercent" to "NaN",
            "rightFrontWindowPercent" to "0",
            "leftRearWindowPercent" to "0",
            "rightRearWindowPercent" to "0",
        )
        // NaN 不能当成 0% 关闭；四扇百分比里有一扇不可信，就应回到未知。
        assertEquals(false, StatusMapper.windowKnown(partial))
        assertNull(StatusMapper.windowOpen(partial))
    }

    @Test
    fun `four closed windows can prove all closed`() {
        val closed = mapOf(
            "driverWindowStatus" to "0",
            "rightFrontWindowStatus" to "0",
            "leftRearWindowStatus" to "0",
            "rightRearWindowStatus" to "0",
        )
        assertTrue(StatusMapper.windowKnown(closed))
        assertEquals(false, StatusMapper.windowOpen(closed))
    }

    @Test
    fun `closing windows are not complete closed evidence`() {
        val closing = mapOf(
            "driverWindowStatus" to "closing",
            "rightFrontWindowStatus" to "closing",
            "leftRearWindowStatus" to "closing",
            "rightRearWindowStatus" to "closing",
        )
        assertEquals(false, StatusMapper.windowKnown(closing))
        assertNull(StatusMapper.windowOpen(closing))
    }

    @Test
    fun `closing statuses plus zero percentages are still not closed evidence`() {
        val closing = mapOf(
            "driverWindowStatus" to "closing",
            "rightFrontWindowStatus" to "closing",
            "leftRearWindowStatus" to "closing",
            "rightRearWindowStatus" to "closing",
            "leftFrontWindowPercent" to "0",
            "rightFrontWindowPercent" to "0",
            "leftRearWindowPercent" to "0",
            "rightRearWindowPercent" to "0",
        )
        // 百分比全 0 不能绕过 closing 过渡态；否则首页会提前显示“车窗已关”。
        assertEquals(false, StatusMapper.windowKnown(closing))
        assertNull(StatusMapper.windowOpen(closing))
    }

    @Test
    fun `charging commands flip the optimistic charge state both ways`() {
        val started = StatusMapper.optimisticSignals(emptyMap(), "开始充电")
        assertEquals("1", started["chargeState"])
        assertEquals(true, StatusMapper.map(
            vin = "VIN",
            capturedAtMs = 0L,
            signals = started,
            capturedAtSource = CapturedAtSource.SERVER,
        ).isCharging)

        val stopped = StatusMapper.optimisticSignals(mapOf("chargeState" to "1"), "停止充电")
        assertEquals("0", stopped["chargeState"])
        assertEquals(false, StatusMapper.map(
            vin = "VIN",
            capturedAtMs = 0L,
            signals = stopped,
            capturedAtSource = CapturedAtSource.SERVER,
        ).isCharging)
    }

    @Test
    fun `closing trunk is unknown not closed`() {
        assertNull(StatusMapper.trunkOpen(mapOf("bbcmBackDoorStatus" to "closing")))
        assertEquals(false, StatusMapper.trunkOpen(mapOf("bbcmBackDoorStatus" to "closed")))
    }
}
