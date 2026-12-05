package com.milan.b01.ui.home

import com.milan.b01.data.ChargeState
import com.milan.b01.data.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页文案里的"不能编数据"与"信号归一"。
 *
 * 两个真实缺陷的回归点：
 * 1. 空调开着但没上报设定温度时，以前显示 "运行中 · 24°C"——24 是编出来的；
 * 2. `openPanels` 直接和 "1" 比较，信号带空格或写成 "true" 时，未关的舱门会被漏报。
 */
class HomeStatusTextTest {

    private fun status(
        signals: Map<String, String>,
        insideTempC: Double? = null,
        chargeState: Int? = null,
        chargeRemainMinutes: Double? = null,
    ) = VehicleStatus(
        vin = "TESTVIN0000000001",
        capturedAtMs = 1L,
        soc = 80.0,
        rangeKm = 400.0,
        odometerKm = 1000.0,
        insideTempC = insideTempC,
        gear = null,
        locked = true,
        chargeState = chargeState,
        chargeRemainMinutes = chargeRemainMinutes,
        speedKmh = null,
        tyrePressures = emptyList(),
        latitude = null,
        longitude = null,
        signals = signals,
    )

    @Test
    fun `空调开着但没有设定温度时不自造 24 度`() {
        val summary = acSummary(status(mapOf("acSwitch" to "1")))
        assertEquals("运行中", summary)
        assertFalse("summary=$summary", summary.contains("24"))
    }

    @Test
    fun `空调开着且有设定温度时照常显示`() {
        assertEquals(
            "运行中 · 25°C",
            acSummary(status(mapOf("acSwitch" to "1", "acSetting" to "25"))),
        )
    }

    @Test
    fun `空调关闭与未知分开报`() {
        assertEquals("已关闭", acSummary(status(mapOf("acSwitch" to "0"))))
        assertEquals("状态未知", acSummary(status(emptyMap())))
    }

    @Test
    fun `空调行补上真实车内温度，不重复到 Hero`() {
        assertEquals(
            "运行中 · 25°C · 车内 22°C",
            acSummary(
                status(
                    mapOf("acSwitch" to "1", "acSetting" to "25"),
                    insideTempC = 22.0,
                ),
            ),
        )
        assertEquals(
            "已关闭 · 车内 22°C",
            acSummary(status(mapOf("acSwitch" to "0"), insideTempC = 22.0)),
        )
        assertEquals(
            "状态未知 · 车内 22°C",
            acSummary(status(emptyMap(), insideTempC = 22.0)),
        )
    }

    @Test
    fun `充电折叠行同时显示时长与功率`() {
        val charging = status(
            mapOf("batteryVoltage" to "380", "batteryCurrent" to "-20"),
            chargeState = ChargeState.CHARGING,
            chargeRemainMinutes = 42.0,
        )
        assertEquals("充电中 · 约 42 分钟 · 7.6 kW", chargeSummary(charging))
    }

    @Test
    fun `未充电时不在摘要里报功率`() {
        val idle = status(
            mapOf("batteryVoltage" to "380", "batteryCurrent" to "-20"),
            chargeState = ChargeState.IDLE,
        )
        assertEquals("未充电", chargeSummary(idle))
    }

    @Test
    fun `舱门信号带空格或 true 也要算作打开`() {
        val panels = openPanels(
            status(
                mapOf(
                    "bbcmBackDoorStatus" to " 1 ",
                    "hoodStatus" to "True",
                    "lbcmDriverDoorStatus" to "0",
                ),
            ),
        )
        assertTrue("panels=$panels", panels.any { it.contains("后备箱") })
        assertTrue("panels=$panels", panels.any { it.contains("前舱") })
        assertEquals("车门不该被算开", 2, panels.size)
    }

    @Test
    fun `未关摘要不重复拼未关后缀`() {
        // openPanels 每项已带“未关”，bodySummary 再拼一次会变成“后备箱未关未关”。
        val trunkOnly = status(mapOf("bbcmBackDoorStatus" to "1"))
        assertEquals("后备箱未关", bodySummary(trunkOnly))

        val doorAndTrunk = status(
            mapOf(
                "lbcmDriverDoorStatus" to "1",
                "bbcmBackDoorStatus" to "1",
            ),
        )
        assertEquals("车门未关、后备箱未关", bodySummary(doorAndTrunk))
    }

    @Test
    fun `全部关闭时列表为空`() {
        assertEquals(
            emptyList<String>(),
            openPanels(status(mapOf("bbcmBackDoorStatus" to "0", "hoodStatus" to "0"))),
        )
    }

    @Test
    fun `只上报一个前舱信号时仍能判全部关闭`() {
        val complete = status(
            mapOf(
                "lbcmDriverDoorStatus" to "0",
                "rbcmDriverDoorStatus" to "0",
                "lbcmLeftRearDoorStatus" to "0",
                "rbcmRightRearDoorStatus" to "0",
                "hoodStatus" to "0",
                "driverWindowStatus" to "0",
                "rightFrontWindowStatus" to "0",
                "leftRearWindowStatus" to "0",
                "rightRearWindowStatus" to "0",
                "bbcmBackDoorStatus" to "0",
            ),
        )
        assertEquals("全部关闭", bodySummary(complete))
    }

    @Test
    fun `两个前舱信号都缺失时不能报全部关闭`() {
        val partial = status(
            mapOf(
                "lbcmDriverDoorStatus" to "0",
                "rbcmDriverDoorStatus" to "0",
                "lbcmLeftRearDoorStatus" to "0",
                "rbcmRightRearDoorStatus" to "0",
                "driverWindowStatus" to "0",
                "rightFrontWindowStatus" to "0",
                "leftRearWindowStatus" to "0",
                "rightRearWindowStatus" to "0",
                "bbcmBackDoorStatus" to "0",
            ),
        )
        assertEquals("部分状态未知", bodySummary(partial))
    }

    @Test
    fun `只报一扇车窗关闭时不能报全部关闭`() {
        val partial = status(
            mapOf(
                "lbcmDriverDoorStatus" to "0",
                "rbcmDriverDoorStatus" to "0",
                "lbcmLeftRearDoorStatus" to "0",
                "rbcmRightRearDoorStatus" to "0",
                "hoodStatus" to "0",
                "fbcmHoodStatus" to "0",
                "bbcmBackDoorStatus" to "0",
                "driverWindowStatus" to "0",
            ),
        )
        assertEquals("部分状态未知", bodySummary(partial))
    }

    @Test
    fun `状态点只报结论，不重复温度或具体舱门`() {
        assertEquals("空调已开", acChipText(status(mapOf("acSwitch" to "1"))))
        assertEquals("空调已关", acChipText(status(mapOf("acSwitch" to "0"))))
        assertEquals("空调未知", acChipText(status(emptyMap())))

        val closed = status(
            mapOf(
                "lbcmDriverDoorStatus" to "0",
                "rbcmDriverDoorStatus" to "0",
                "lbcmLeftRearDoorStatus" to "0",
                "rbcmRightRearDoorStatus" to "0",
                "driverWindowStatus" to "0",
                "rightFrontWindowStatus" to "0",
                "leftRearWindowStatus" to "0",
                "rightRearWindowStatus" to "0",
                "bbcmBackDoorStatus" to "0",
                "hoodStatus" to "0",
            ),
        )
        val openDoor = closed.copy(
            signals = closed.signals + ("lbcmDriverDoorStatus" to "1"),
        )
        assertEquals("车身已关", bodyChipText(closed))
        assertEquals("有未关", bodyChipText(openDoor))
        assertEquals("状态未知", bodyChipText(status(emptyMap())))
    }
}
