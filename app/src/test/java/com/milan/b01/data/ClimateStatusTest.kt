package com.milan.b01.data

import com.milan.b01.protocol.SeatKind
import com.milan.b01.protocol.SeatPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 座舱回读只认车端真的上报过的信号。
 *
 * 参考 App 0.9.5 把 `acActualFanLevel`/`defrostStatus`/`accessoryStates` 做成了 DTO 字段；
 * MILAN 没有那份后端，只能从原始信号重建。这里固定“有哪些字段才显示哪些话”，
 * 防止以后为了界面好看又回落成默认值。
 */
class ClimateStatusTest {

    @Test
    fun `完整信号映射成可读摘要`() {
        val climate = StatusMapper.climate(
            mapOf(
                "acSetting" to "23.5",
                "acAirVolume" to "3",
                "acOperateMode" to "manual",
                "climateMode" to "cold",
                "recirculationMode" to "in",
                "windshieldDefrost" to "1",
                "driverSeatHeating" to "2",
                "passengerSeatVentilation" to "3",
            ),
        )

        assertEquals(23.5, climate.setTempC!!, 0.001)
        assertEquals(3, climate.fanLevel)
        assertEquals(false, climate.auto)
        assertEquals("制冷", climate.thermalLabel)
        assertEquals("内循环", climate.recirculationLabel)
        assertEquals(true, climate.defrost)
        assertEquals("风量 3 档 · 手动 · 制冷 · 内循环", climate.line)
        assertEquals(2, climate.seat(SeatPosition.DRIVER)?.heatLevel)
        assertEquals(3, climate.seat(SeatPosition.PASSENGER)?.ventLevel)
        assertTrue(climate.anySeatKnown)
    }

    @Test
    fun `缺失字段保持 null 而不是默认值`() {
        val climate = StatusMapper.climate(mapOf("acSwitch" to "1"))

        assertNull(climate.setTempC)
        assertNull(climate.fanLevel)
        assertNull(climate.auto)
        assertNull(climate.thermalLabel)
        assertNull(climate.line)
        assertNull(climate.defrost)
        assertFalse(climate.anySeatKnown)
    }

    @Test
    fun `座椅档位接受整数浮点与开关值超过三档视为未知`() {
        val signals = mapOf(
            "driverSeatHeating" to "2.0",
            "driverSeatVentilation" to "off",
            "passengerSeatHeating" to "true",
            "passengerSeatVentilation" to "4",
            "leftRearSeatHeating" to " 1 ",
        )

        assertEquals(2, StatusMapper.seatLevel(signals, SeatPosition.DRIVER, SeatKind.HEAT))
        assertEquals(0, StatusMapper.seatLevel(signals, SeatPosition.DRIVER, SeatKind.VENT))
        assertEquals(1, StatusMapper.seatLevel(signals, SeatPosition.PASSENGER, SeatKind.HEAT))
        assertNull(StatusMapper.seatLevel(signals, SeatPosition.PASSENGER, SeatKind.VENT))
        assertEquals(1, StatusMapper.seatLevel(signals, SeatPosition.LEFT_REAR, SeatKind.HEAT))
        assertNull(StatusMapper.seatLevel(signals, SeatPosition.RIGHT_REAR, SeatKind.HEAT))
    }

    @Test
    fun `空调与座椅指令成功后乐观翻转对应信号`() {
        val climateSignals = StatusMapper.optimisticSignals(
            mapOf("acSwitch" to "0", "acSetting" to "24"),
            "设定空调 22°C 3 档 制冷",
        )
        assertEquals("1", climateSignals["acSwitch"])
        assertEquals("22", climateSignals["acSetting"])
        assertEquals("3", climateSignals["acAirVolume"])
        assertEquals("cold", climateSignals["climateMode"])
        assertEquals("manual", climateSignals["acOperateMode"])

        val seatSignals = StatusMapper.optimisticSignals(
            mapOf("driverSeatHeating" to "0"),
            "主驾座椅加热 2 档",
        )
        assertEquals("2", seatSignals["driverSeatHeating"])

        val offSignals = StatusMapper.optimisticSignals(
            mapOf("driverSeatVentilation" to "2"),
            "关闭主驾座椅通风",
        )
        assertEquals("0", offSignals["driverSeatVentilation"])
    }

    @Test
    fun `精确空调与座椅共用座舱 TTL`() {
        assertEquals(
            ControlCommandTtl.CLIMATE_TTL_MS,
            ControlCommandTtl.ttlMs("设定空调 22°C 3 档 制冷"),
        )
        assertEquals(
            ControlCommandTtl.CLIMATE_TTL_MS,
            ControlCommandTtl.ttlMs("主驾座椅加热 2 档"),
        )
        assertEquals(ControlCommandTtl.CLIMATE_TTL_MS, ControlCommandTtl.ttlMs("开空调"))
        assertEquals(ControlCommandTtl.SENSITIVE_TTL_MS, ControlCommandTtl.ttlMs("解锁"))
        assertEquals(ControlCommandTtl.DEFAULT_TTL_MS, ControlCommandTtl.ttlMs("鸣笛寻车"))
    }
}
