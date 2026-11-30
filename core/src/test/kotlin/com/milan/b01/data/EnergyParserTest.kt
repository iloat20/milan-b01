package com.milan.b01.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 能耗解析：字段全部来自三个已验证接口的固定路径。
 *
 * 以前这里断言的是"哪个数组更像趋势"；现在三个接口各管一段数据，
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

    private fun compositionResponse() = JSONObject(
        """{"code":0,"data":{"driverEC":"52.6","acEC":"8.1","otherEC":"3.3"}}""",
    )

    @Test
    fun `三份响应合并后每个数字都落到确定字段`() {
        val report = EnergyParser.parse(
            recentMileage = mileageResponse(),
            weekly = weeklyResponse(),
            composition = compositionResponse(),
            nowMs = 1_700_000_000_000L,
        )

        // 综合能耗不再由"累计 ÷ 里程"推算，直接用周能耗接口的 rankResult。
        assertEquals(12.4, report.averageConsumption!!, 1e-6)
        assertEquals("31%", report.rankLabel)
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
    fun `周趋势来自 weeklyEC 且带上周区间`() {
        val report = EnergyParser.parse(weekly = weeklyResponse())

        assertEquals(6, report.weeklyTrend.size)
        assertEquals("2026-11-09", report.weeklyTrend.last().label)
        assertEquals("2026-11-15", report.weeklyTrend.last().endLabel)
        assertEquals(12.4, report.weeklyTrend.last().value, 1e-6)
    }

    @Test
    fun `构成拆成驱动空调停车等待机`() {
        val report = EnergyParser.parse(composition = compositionResponse())

        assertEquals(
            listOf("驱动", "空调", "停车/哨兵"),
            report.composition.map { it.label },
        )
        assertEquals(64.0, report.compositionTotal, 1e-6)
        assertEquals(52.6, report.driveEnergyKwh!!, 1e-6)
        assertEquals(64.0, report.wholeVehicleEnergyKwh!!, 1e-6)
        assertEquals(11.4, report.accessoryEnergyKwh!!, 1e-6)
        assertEquals(3.3, report.parkingAndStandbyKwh!!, 1e-6)
    }

    @Test
    fun `只有驱动字段时不拿部分和冒充整车`() {
        val report = EnergyParser.parse(
            composition = JSONObject("""{"data":{"driverEC":"52.6"}}""" ),
        )

        assertEquals(52.6, report.driveEnergyKwh!!, 1e-6)
        assertNull(report.wholeVehicleEnergyKwh)
        assertNull(report.accessoryEnergyKwh)
        assertFalse(report.breakdown.hasAccessoryBreakdown)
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
            composition = null,
        )

        assertEquals(12.4, report.averageConsumption!!, 1e-6)
        assertNull(report.totalMileageKm)
        assertTrue(report.composition.isEmpty())
    }

    @Test
    fun `云端逐段行程进入报表且只有行程时不算整页有能耗`() {
        val report = EnergyParser.parse(
            recentMileage = JSONObject(
                """
                {"data":{"drivingRecordList":[
                  {"routeStartTs":1763359380000,"routeEndTs":1763360040000,
                   "totalMileage":2.0,"totalEnergy":0.19,"maxSpeed":45.0}
                ]}}
                """.trimIndent(),
            ),
            vin = "LPAB1234567890626",
            nowMs = 1_700_000_000_000L,
        )

        assertEquals(1, report.serverTrips.size)
        assertEquals(2.0, report.serverTrips[0].distanceKm, 1e-6)
        assertEquals(45.0, report.serverTrips[0].maxSpeedKmh!!, 1e-6)
        assertEquals("LPAB1234567890626", report.serverTrips[0].vin)
        // 行程不是能耗字段：isEmpty 仍表示“没有能耗数字”，hasAnyData 才表示整页有内容。
        assertTrue(report.isEmpty)
        assertTrue(report.hasAnyData)
    }

    @Test
    fun `空壳与脏值不产出任何数字`() {
        val report = EnergyParser.parse(
            recentMileage = JSONObject("""{"code":0,"data":{"detail":[],"totalmileage":"--","totalEnergy":"--"}}"""),
            weekly = JSONObject("""{"code":0,"data":{"rankResult":{},"weeklyEC":[]}}"""),
            composition = JSONObject("""{"code":0,"data":{}}"""),
        )

        assertTrue(report.isEmpty)
        assertTrue(report.rawFields.isNotEmpty())
    }

    /** 2026-11-17 12:00 Asia/Shanghai。 */
    private val nov17Noon: Long =
        java.time.Instant.parse("2026-11-17T04:00:00Z").toEpochMilli()

    @Test
    fun `当天里程与逐日能耗只认 day 等于今天的那一行`() {
        val response = JSONObject(
            """
            {"code":0,"data":{
              "detail":[
                {"day":"2026-11-16","accumulatedMileage":34.5},
                {"day":"2026-11-17","accumulatedMileage":12.4,"accumulatedEnergy":2.1},
                {"day":"2026-11-18","accumulatedMileage":99.0}
              ]
            }}
            """.trimIndent(),
        )

        val report = EnergyParser.parse(recentMileage = response, nowMs = nov17Noon)

        // 今天用 2026-11-17 那行，不拿"最后一行"（11-18，还是明天）冒充今天。
        assertEquals(12.4, report.todayMileageKm!!, 1e-6)
        assertEquals(2.1, report.todayEnergyKwh!!, 1e-6)
    }

    @Test
    fun `逐日能耗缺失时用当天行程合计，行程不全则保持空`() {
        val withTrips = JSONObject(
            """
            {"code":0,"data":{
              "detail":[{"day":"2026-11-17","accumulatedMileage":20.0}],
              "drivingRecordList":[
                {"routeStartTs":1794897000000,"routeEndTs":1794898800000,"totalMileage":8.0,"totalEnergy":1.2},
                {"routeStartTs":1794900600000,"routeEndTs":1794902400000,"totalMileage":12.0,"totalEnergy":1.8}
              ]
            }}
            """.trimIndent(),
        )
        val report = EnergyParser.parse(recentMileage = withTrips, nowMs = nov17Noon)
        assertEquals(20.0, report.todayMileageKm!!, 1e-6)
        assertEquals(3.0, report.todayEnergyKwh!!, 1e-6)

        // 其中一段没有电量：合计就不成立，不能把 1.2 kWh 显示成"今天用了 1.2"。
        val partial = JSONObject(
            """
            {"code":0,"data":{
              "detail":[{"day":"2026-11-17","accumulatedMileage":20.0}],
              "drivingRecordList":[
                {"routeStartTs":1794897000000,"routeEndTs":1794898800000,"totalMileage":8.0,"totalEnergy":1.2},
                {"routeStartTs":1794900600000,"routeEndTs":1794902400000,"totalMileage":12.0}
              ]
            }}
            """.trimIndent(),
        )
        val partialReport = EnergyParser.parse(recentMileage = partial, nowMs = nov17Noon)
        assertNull(partialReport.todayEnergyKwh)
        assertEquals(20.0, partialReport.todayMileageKm!!, 1e-6)
    }

    @Test
    fun `没有今天的行就不编一个当天里程`() {
        val report = EnergyParser.parse(
            recentMileage = JSONObject(
                """{"code":0,"data":{"detail":[{"day":"2026-11-15","accumulatedMileage":34.5}]}}""",
            ),
            nowMs = nov17Noon,
        )
        assertNull(report.todayMileageKm)
        assertNull(report.todayEnergyKwh)
    }

    @Test
    fun `逐段行程可以由另一个窗口覆盖，趋势仍用近 7 天`() {
        val trips = listOf(
            ServerTrip(
                vin = "LPAB1234567890626",
                startMs = 1794705600000,
                endMs = 1794712800000,
                distanceKm = 21.0,
            ),
        )

        val report = EnergyParser.parse(
            recentMileage = JSONObject(
                """{"code":0,"data":{"detail":[{"day":"2026-11-17","accumulatedMileage":12.4}]}}""",
            ),
            weekly = weeklyResponse(),
            nowMs = nov17Noon,
            vin = "LPAB1234567890626",
            tripsOverride = trips,
        )

        // 行程来自历史窗口；里程趋势与今日里程仍来自近 7 天，不被历史窗口的长列表顶掉。
        assertEquals(1, report.serverTrips.size)
        assertEquals(12.4, report.todayMileageKm!!, 1e-6)
        assertEquals(1, report.mileageTrend.size)
        assertEquals(12.4, report.averageConsumption!!, 1e-6)
    }
}
