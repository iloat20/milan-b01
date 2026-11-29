package com.milan.b01.ui.home

import com.milan.b01.data.StatusMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 充电/空调/胎压只读标签：
 * 只认官方独立信号位，缺键就不出标签，不做任何推断兜底。
 */
class HomeTagsTest {

    private fun status(signals: Map<String, String> = emptyMap()) =
        StatusMapper.map(vin = "VIN-TEST", capturedAtMs = 1_000L, signals = signals)

    @Test
    fun `charging splits fast and slow but stays silent when unobserved`() {
        assertEquals(
            listOf("直流快充"),
            chargeTags(status(mapOf("chargeState" to "1", "dcInputFastCharge" to "1"))),
        )
        assertEquals(
            listOf("交流慢充"),
            chargeTags(status(mapOf("chargeState" to "1", "dcInputFastCharge" to "0"))),
        )
        // 在充电但没报快慢充：只保留充电事实，不猜一种桩。
        assertEquals(
            emptyList<String>(),
            chargeTags(status(mapOf("chargeState" to "1"))),
        )
    }

    @Test
    fun `gun in place only shows when not charging`() {
        assertEquals(
            listOf("已插枪"),
            chargeTags(status(mapOf("chargeState" to "0", "acInputSlowCharge" to "1"))),
        )
        // 已在充电时"已插枪"是冗余信息，不占标签位。
        assertEquals(
            listOf("交流慢充"),
            chargeTags(
                status(
                    mapOf(
                        "chargeState" to "1",
                        "dcInputFastCharge" to "0",
                        "acInputSlowCharge" to "1",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `full and healthy tags come from their own flags`() {
        assertEquals(
            listOf("已充满", "健康充电"),
            chargeTags(status(mapOf("chargeState" to "2", "chargeCompleted" to "1", "healthyChargeEnabled" to "true"))),
        )
        assertEquals(emptyList<String>(), chargeTags(status()))
    }

    @Test
    fun `rapid label only trusts the running flags`() {
        assertEquals("极速降温中", rapidClimateLabel(status(mapOf("rapidCooling" to "1"))))
        assertEquals("极速升温中", rapidClimateLabel(status(mapOf("rapidHeating" to "1"))))
        // 只有温度/风量，没有运行位：不能推断“正在极速”。
        assertNull(rapidClimateLabel(status(mapOf("acSwitch" to "1", "acAirVolume" to "7"))))
    }

    @Test
    fun `tyre alert maps only the documented states`() {
        assertEquals("欠压", tyreAlertLabel("1"))
        assertEquals("过压", tyreAlertLabel("2"))
        assertNull(tyreAlertLabel("0"))
        assertNull(tyreAlertLabel(null))
        assertNull(tyreAlertLabel("9"))
    }

    @Test
    fun `sunshade opening is null unless it is a finite percentage`() {
        assertEquals(35.0, sunshadeOpening(status(mapOf("roofOpening" to "35"))))
        assertEquals(0.0, sunshadeOpening(status(mapOf("roofOpening" to "0"))))
        assertNull(sunshadeOpening(status()))
        assertNull(sunshadeOpening(status(mapOf("roofOpening" to "undefined"))))
        // 越界值不能显示成“开 120%”。
        assertNull(sunshadeOpening(status(mapOf("roofOpening" to "120"))))
    }

    @Test
    fun `battery preheat distinguishes running from unknown`() {
        assertEquals(true, batteryPreheatActive(status(mapOf("batteryThermalRequest" to "4"))))
        assertEquals(false, batteryPreheatActive(status(mapOf("batteryThermalRequest" to "0"))))
        assertNull(batteryPreheatActive(status()))
        assertNull(batteryPreheatActive(status(mapOf("batteryThermalRequest" to "ptcon"))))
    }
}
