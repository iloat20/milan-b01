package com.milan.b01.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解析契约测试：锁住「每段数据只来自它自己的接口」。
 *
 * fixture 按 leapauto 的接口契约构造：里程明细是 `day + accumulatedMileage`，
 * 周趋势是 `weeklyEC[weekStart/weekEnd/hundredKmEC]`，构成是 `driverEC/acEC/otherEC`。
 * 换成抓包原文时断言不用改——只要字段路径还是这三个接口的写法。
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
    fun `构成只认 driverEC_acEC_otherEC`() {
        val composition = JSONObject(
            """
            {"data":{
              "driverEC":52.6,"acEC":8.1,"otherEC":3.3,
              "composition":[
                {"name":"混进来的明细1","value":1},
                {"name":"混进来的明细2","value":2}
              ]
            }}
            """.trimIndent(),
        )

        val report = EnergyParser.parse(composition = composition)

        assertEquals(
            listOf("驱动电耗", "空调电耗", "停车/哨兵等待机（其他）"),
            report.composition.map { it.label },
        )
        assertEquals(64.0, report.compositionTotal, 1e-6)
    }

    @Test
    fun `原始字段折叠不包含协议头与敏感字段`() {
        val mileage = JSONObject(
            """
            {"code":0,"msg":"ok","result":{"code":0},
             "data":{"totalmileage":6101,"vin":"LPAB1234567890626","token":"secret-token"}}
            """.trimIndent(),
        )

        val report = EnergyParser.parse(recentMileage = mileage)

        assertTrue(report.rawFields.any { it.first == "totalmileage" })
        assertFalse(report.rawFields.any { it.first == "code" })
        assertFalse(report.rawFields.any { it.first == "msg" })
        assertFalse(report.rawFields.any { it.first == "vin" })
        assertFalse(report.rawFields.any { it.first == "token" })
    }

    @Test
    fun `原始字段折叠最多保留 60 条且不遍历整段历史`() {
        val rows = (1..300).joinToString(",") { index ->
            """{"day":"2026-10-${index.toString().padStart(2, '0')}","accumulatedMileage":$index,"note":"row-$index"}"""
        }
        val mileage = JSONObject("""{"data":{"detail":[$rows]}}""")

        val report = EnergyParser.parse(recentMileage = mileage)

        assertTrue(report.rawFields.isNotEmpty())
        assertTrue(report.rawFields.size <= 60)
        assertEquals(report.rawFields.size, report.rawFields.distinctBy { it.first }.size)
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
