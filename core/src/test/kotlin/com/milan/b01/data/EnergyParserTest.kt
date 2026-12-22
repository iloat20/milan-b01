package com.milan.b01.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 能耗解析：字段全部来自两个已验证接口的固定路径。
 *
 * 以前这里断言的是"哪个数组更像趋势"；现在两个接口各管一段数据，
 * 一旦有人又把 `detail` 当成趋势、或把 `totalMileage` 换个写法，这些断言会立刻失败。
 */
class EnergyParserTest {

    private fun mileageResponse() = JSONObject(
        """
        {"code":0,"msg":"ok","data":{
          "totalmileage":"6105 km",
          "totalEnergy":"771.4 kWh",
          "deliveryDays":"183",
          "detail":[
            {"day":"2026-11-10","accumulatedMileage":12.5},
            {"day":"2026-11-11","accumulatedMileage":0.0},
            {"day":"2026-11-12","accumulatedMileage":23.4},
            {"day":"2026-11-13","accumulatedMileage":18.7},
            {"day":"2026-11-14","accumulatedMileage":31.1},
            {"day":"2026-11-15","accumulatedMileage":44.2},
            {"day":"2026-11-16","accumulatedMileage":34.5},
            {"day":"2026-11-17","accumulatedMileage":52.1}
          ]
        }}
        """.trimIndent(),
    )

    private fun weeklyResponse() = JSONObject(
        """
        {"code":0,"data":{
          "rankResult":{"hundredKmEC":"12.4","rank":"31%"},
          "weeklyEC":[
            {"weekStart":"2026-10-05","weekEnd":"2026-10-11","hundredKmEC":13.1},
            {"weekStart":"2026-10-12","weekEnd":"2026-10-18","hundredKmEC":12.8},
            {"weekStart":"2026-10-19","weekEnd":"2026-10-25","hundredKmEC":14.0},
            {"weekStart":"2026-10-26","weekEnd":"2026-11-01","hundredKmEC":12.2},
            {"weekStart":"2026-11-02","weekEnd":"2026-11-08","hundredKmEC":11.9},
            {"weekStart":"2026-11-09","weekEnd":"2026-11-15","hundredKmEC":12.4}
          ]
        }}
        """.trimIndent(),
    )

    @Test
    fun `两份响应合并后每个数字都落到确定字段`() {
        val report = EnergyParser.parse(
            recentMileage = mileageResponse(),
            weekly = weeklyResponse(),
            nowMs = 1_700_000_000_000L,
        )

        // 综合能耗不再由"累计 ÷ 里程"推算，直接用周能耗接口的 rankResult。
        assertEquals(12.4, report.averageConsumption!!, 1e-6)
        assertEquals(771.4, report.cumulativeEnergyKwh!!, 1e-6)
        assertEquals(6105.0, report.totalMileageKm!!, 1e-6)
        assertEquals(183, report.deliveryDays)
        assertEquals(1_700_000_000_000L, report.capturedAtMs)
    }

    @Test
    fun `近 7 天里程只取最近 7 行并求和`() {
        val report = EnergyParser.parse(recentMileage = mileageResponse())

        // 8 行里丢掉最前面的 11-10，剩下 11-11…11-17
        assertEquals(7, report.mileageTrend.size)
        assertEquals("2026-11-11", report.mileageTrend.first().label)
        assertEquals("2026-11-17", report.mileageTrend.last().label)
        assertEquals(0.0 + 23.4 + 18.7 + 31.1 + 44.2 + 34.5 + 52.1, report.recentMileageKm!!, 1e-6)
    }

    @Test
    fun `derives average from cumulative energy and mileage`() {
        val report = EnergyParser.parse(
            recentMileage = JSONObject("""{"data":{"totalmileage":1000,"totalEnergy":150}}"""),
        )

        assertNull(report.averageConsumption)
        assertEquals(15.0, report.derivedAverageConsumption!!, 1e-6)
    }

    @Test
    fun `单份响应失败时其余字段仍然可用`() {
        val report = EnergyParser.parse(
            recentMileage = null,
            weekly = weeklyResponse(),
        )

        assertEquals(12.4, report.averageConsumption!!, 1e-6)
        assertNull(report.totalMileageKm)
    }

    @Test
    fun `空壳与脏值不产出任何数字`() {
        val report = EnergyParser.parse(
            recentMileage = JSONObject("""{"code":0,"data":{"detail":[],"totalmileage":"--","totalEnergy":"--"}}"""),
            weekly = JSONObject("""{"code":0,"data":{"rankResult":{},"weeklyEC":[]}}"""),
        )

        assertTrue(report.isEmpty)
    }
}
