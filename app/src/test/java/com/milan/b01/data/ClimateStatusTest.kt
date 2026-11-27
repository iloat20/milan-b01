package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 座舱回读只认车端真的上报过的信号。
 *
 * 参考 App 0.9.5 把 `acActualFanLevel`/`defrostStatus` 做成了 DTO 字段；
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
            ),
        )

        assertEquals(23.5, climate.setTempC!!, 0.001)
        assertEquals(3, climate.fanLevel)
        assertEquals(false, climate.auto)
        assertEquals("制冷", climate.thermalLabel)
        assertEquals("内循环", climate.recirculationLabel)
        assertEquals(true, climate.defrost)
        assertEquals("风量 3 档 · 手动 · 制冷 · 内循环", climate.line)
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
    }

    @Test
    fun `精确空调指令成功后乐观翻转对应信号`() {
        val climateSignals = StatusMapper.optimisticSignals(
            mapOf("acSwitch" to "0", "acSetting" to "24"),
            "设定空调 22°C 3 档 制冷",
        )
        assertEquals("1", climateSignals["acSwitch"])
        assertEquals("22", climateSignals["acSetting"])
        assertEquals("3", climateSignals["acAirVolume"])
        assertEquals("cold", climateSignals["climateMode"])
        assertEquals("manual", climateSignals["acOperateMode"])
    }

    @Test
    fun `精确空调使用座舱 TTL`() {
        assertEquals(
            ControlCommandTtl.CLIMATE_TTL_MS,
            ControlCommandTtl.ttlMs("设定空调 22°C 3 档 制冷"),
        )
        assertEquals(ControlCommandTtl.CLIMATE_TTL_MS, ControlCommandTtl.ttlMs("开空调"))
        assertEquals(ControlCommandTtl.SENSITIVE_TTL_MS, ControlCommandTtl.ttlMs("解锁"))
        assertEquals(ControlCommandTtl.DEFAULT_TTL_MS, ControlCommandTtl.ttlMs("鸣笛寻车"))
    }
}
