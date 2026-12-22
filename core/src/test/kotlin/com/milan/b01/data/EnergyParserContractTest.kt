package com.milan.b01.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解析契约测试：锁住「每段数据只来自它自己的接口」。
 *
 * fixture 按 leapauto 的接口契约构造：里程明细是 `day + accumulatedMileage`，
 * 周趋势是 `weeklyEC[weekStart/weekEnd/hundredKmEC]`。
 * 换成抓包原文时断言不用改——只要字段路径还是这两个接口的写法。
 */
class EnergyParserContractTest {

    @Test
    fun `里程明细里的更长列表不会变成周趋势`() {
        val rows = (1..30).joinToString(",") { index ->
            """{"day":"2026-10-${index.toString().padStart(2, '0')}","accumulatedMileage":$index}"""
        }
        val mileage = JSONObject("""{"data":{"detail":[$rows]}}""")

        val report = EnergyParser.parse(recentMileage = mileage)

        assertEquals(7, report.mileageTrend.size)
        assertTrue(report.weeklyTrend.isEmpty())
        assertNull(report.averageConsumption)
    }

    @Test
    fun `周接口里的无关列表不会顶替 weeklyEC`() {
        val trips = (1..30).joinToString(",") { index ->
            """{"day":"2026-10-${index.toString().padStart(2, '0')}","value":$index}"""
        }
        val weekly = JSONObject(
            """
            {"data":{
              "rankResult":{"hundredKmEC":12.4,"rank":"31%"},
              "weeklyEC":[
                {"weekStart":"2026-11-02","weekEnd":"2026-11-08","hundredKmEC":11.9},
                {"weekStart":"2026-11-09","weekEnd":"2026-11-15","hundredKmEC":12.4}
              ],
              "tripList":[$trips]
            }}
            """.trimIndent(),
        )

        val report = EnergyParser.parse(weekly = weekly)

        assertEquals(2, report.weeklyTrend.size)
        assertEquals("2026-11-09", report.weeklyTrend.last().label)
        assertEquals(12.4, report.averageConsumption!!, 1e-6)
    }

    @Test
    fun `未知结构返回空报告而不是猜一个数字`() {
        val unknown = JSONObject(
            """{"data":{"energyConsumption":13.5,"cumulativeEnergy":1200,"tripList":[{"day":"11-01","value":8}]}}""",
        )

        val report = EnergyParser.parse(recentMileage = unknown)

        assertTrue(report.isEmpty)
        assertNull(report.averageConsumption)
        assertTrue(report.weeklyTrend.isEmpty())
    }
}
