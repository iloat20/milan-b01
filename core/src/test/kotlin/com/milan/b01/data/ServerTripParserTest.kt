package com.milan.b01.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 服务端逐段行程契约：时间/里程/耗电/最高车速是稳定字段；
 * 地址、SOC、续航是可选字段，缺了不能硬补。
 */
class ServerTripParserTest {

    @Test
    fun `解析 11 字段行程并按开始时间倒序`() {
        val response = JSONObject(
            """
            {"result":"0","data":{"total":2,"list":[
              {"routeStartTs":1763359380000,"routeEndTs":1763360040000,
               "totalMileage":2.0,"totalEnergy":0.19,"maxSpeed":45.0},
              {"routeStartTs":1763260000000,"routeEndTs":1763263600000,
               "totalMileage":"12.5","totalEnergy":"1.8","maxSpeed":"62"}
            ]}}
            """.trimIndent(),
        )

        val records = ServerTripParser.parse(response, VIN)

        assertEquals(2, records.size)
        assertEquals(1763359380000L, records[0].startMs)
        assertEquals(2.0, records[0].distanceKm, 0.001)
        assertEquals(0.19, records[0].energyKwh!!, 0.001)
        assertEquals(45.0, records[0].maxSpeedKmh!!, 0.001)
        assertEquals(9.5, records[0].efficiencyKwhPer100Km!!, 0.001)
        assertEquals(660_000L, records[0].durationMs)
        assertEquals(12.5, records[1].distanceKm, 0.001)
        assertEquals(1.8, records[1].energyKwh!!, 0.001)
    }

    @Test
    fun `可选地址 SOC 续航有则填 没有保持空`() {
        val response = JSONObject(
            """
            {"result":"0","data":{"list":[
              {"routeStartTs":1763359380000,"routeEndTs":1763360040000,
               "totalMileage":2.0,"totalEnergy":0.19,
               "startAddress":"会昌县避难广场","endAddress":"会昌中心小区",
               "startSoc":99,"endSoc":98,"startRange":500,"endRange":497},
              {"routeStartTs":1763260000000,"routeEndTs":1763263600000,
               "totalMileage":2.0}
            ]}}
            """.trimIndent(),
        )

        val records = ServerTripParser.parse(response, VIN)

        assertEquals("会昌县避难广场", records[0].startAddress)
        assertEquals("会昌中心小区", records[0].endAddress)
        assertEquals(1.0, records[0].socDrop!!, 0.001)
        assertEquals(3.0, records[0].rangeDropKm!!, 0.001)
        assertNull(records[1].energyKwh)
        assertNull(records[1].efficiencyKwhPer100Km)
        assertNull(records[1].startAddress)
        assertNull(records[1].socDrop)
    }

    @Test
    fun `秒级时间戳兼容成毫秒 坏记录直接丢弃`() {
        val response = JSONObject(
            """
            {"result":"0","data":{"list":[
              {"routeStartTs":1763359380,"routeEndTs":1763360040,"totalMileage":2},
              {"routeStartTs":1763359380000,"routeEndTs":1763359380000,"totalMileage":2},
              {"routeStartTs":1763359380000,"routeEndTs":1763360040000,"totalMileage":0},
              {"routeStartTs":1763359380000,"routeEndTs":1763360040000}
            ]}}
            """.trimIndent(),
        )

        val records = ServerTripParser.parse(response, VIN)

        assertEquals(1, records.size)
        assertEquals(1763359380000L, records[0].startMs)
        assertEquals(1763360040000L, records[0].endMs)
    }

    @Test
    fun `从 CN 逐日明细的 drivingRecordList 解析行程`() {
        val response = JSONObject(
            """
            {"result":0,"data":{"totalAccumulatedMileage":31,"detail":[
              {"day":"2026-11-17","currentMileage":6103,"accumulatedMileage":2,
               "drivingRecordList":[
                 {"routeStartTs":1763359380000,"routeEndTs":1763360040000,
                  "totalMileage":2.0,"totalEnergy":0.19,"maxSpeed":45.0}
               ]},
              {"day":"2026-11-16","currentMileage":6101,"accumulatedMileage":29,
               "drivingRecordList":[]}
            ]}}
            """.trimIndent(),
        )

        val records = ServerTripParser.parseEnergyDetail(response, VIN)

        assertEquals(1, records.size)
        assertEquals(2.0, records[0].distanceKm, 0.001)
        assertEquals(0.19, records[0].energyKwh!!, 0.001)
        assertEquals(9.5, records[0].efficiencyKwhPer100Km!!, 0.001)
    }

    @Test
    fun `drivingRecordList 为空时返回空列表而不是报错`() {
        val response = JSONObject(
            """{"result":0,"data":{"detail":[{"day":"2026-11-17","drivingRecordList":[]}]}}""",
        )

        assertEquals(0, ServerTripParser.parseEnergyDetail(response, VIN).size)
    }

    @Test
    fun `分页总数兼容数字和字符串`() {
        assertEquals(12, ServerTripParser.total(JSONObject("""{"data":{"total":12}}"""))!!)
        assertEquals(12, ServerTripParser.total(JSONObject("""{"data":{"totalCount":"12"}}"""))!!)
        assertNull(ServerTripParser.total(JSONObject("""{"data":{"list":[]}}""")))
    }

    private companion object {
        const val VIN = "LPAB1234567890626"
    }
}
