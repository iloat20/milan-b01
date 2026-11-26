package com.milan.b01.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 服务端充电历史：只接受服务端真实有的字段，缺字段/坏时间不能硬画。
 *
 * 最关键的回归点是“没有 SOC 也不补 0”：解析结果里根本没有 SOC 字段，
 * 界面因此不会出现 `0% → 0%` 这种假区间。
 */
class ServerChargeParserTest {

    @Test
    fun `解析毫秒时间 电量 充电类型并按开始时间倒序`() {
        val response = JSONObject(
            """
            {"result":"0","data":{"total":2,"list":[
              {"chargeGunStartTs":1700000000000,"chargeGunEndTs":1700003600000,
               "chargeType":"2","chargeInEnergy":31.2,
               "chargeStartLongitude":114.9,"chargeStartLatitude":25.8,"zone":"Asia/Shanghai"},
              {"chargeGunStartTs":1690000000000,"chargeGunEndTs":1690007200000,
               "chargeType":"1","chargeInEnergy":"7.5"}
            ]}}
            """.trimIndent(),
        )

        val records = ServerChargeParser.parse(response, VIN)

        assertEquals(2, records.size)
        assertEquals(1700000000000L, records[0].startMs)
        assertEquals(31.2, records[0].energyKwh, 0.001)
        assertEquals(ServerChargeKind.DC, records[0].kind)
        assertEquals(114.9, records[0].longitude!!, 0.001)
        assertEquals(ServerChargeKind.AC, records[1].kind)
        assertEquals(7.5, records[1].energyKwh, 0.001)
        assertNull(records[1].longitude)
    }

    @Test
    fun `秒级时间戳兼容成毫秒 不会画到 1970 年`() {
        val response = JSONObject(
            """
            {"result":"0","data":{"list":[
              {"chargeGunStartTs":1700000000,"chargeGunEndTs":1700003600,"chargeInEnergy":10}
            ]}}
            """.trimIndent(),
        )

        val records = ServerChargeParser.parse(response, VIN)

        assertEquals(1, records.size)
        assertEquals(1700000000000L, records[0].startMs)
        assertEquals(1700003600000L, records[0].endMs)
    }

    @Test
    fun `结束时间不成立或缺少时间的记录直接丢弃`() {
        val response = JSONObject(
            """
            {"result":"0","data":{"list":[
              {"chargeGunStartTs":1700000000000,"chargeGunEndTs":1700000000000,"chargeInEnergy":5},
              {"chargeGunStartTs":1700000000000,"chargeInEnergy":5},
              {"chargeGunStartTs":1700000000000,"chargeGunEndTs":1700003600000},
              {"chargeGunStartTs":1690000000000,"chargeGunEndTs":1690003600000,"chargeInEnergy":6}
            ]}}
            """.trimIndent(),
        )

        val records = ServerChargeParser.parse(response, VIN)

        assertEquals(1, records.size)
        assertEquals(1690000000000L, records[0].startMs)
        assertEquals(ServerChargeKind.UNKNOWN, records[0].kind)
    }

    @Test
    fun `没有 data 或 list 时返回空列表而不是崩`() {
        assertEquals(0, ServerChargeParser.parse(JSONObject("""{"result":"0"}"""), VIN).size)
        assertEquals(0, ServerChargeParser.parse(JSONObject("""{"result":"0","data":null}"""), VIN).size)
        assertEquals(0, ServerChargeParser.parse(JSONObject("""{"result":"0","data":{"list":[]}}"""), VIN).size)
    }

    @Test
    fun `分页总数兼容数字和字符串`() {
        assertEquals(12, ServerChargeParser.total(JSONObject("""{"data":{"total":12}}"""))!!)
        assertEquals(12, ServerChargeParser.total(JSONObject("""{"data":{"totalCount":"12"}}"""))!!)
        assertNull(ServerChargeParser.total(JSONObject("""{"data":{"list":[]}}""")))
    }

    @Test
    fun `平均功率在零时长时为空 正常时按小时算`() {
        val record = ServerChargeSession(
            vin = VIN,
            startMs = 1_700_000_000_000L,
            endMs = 1_700_000_000_000L,
            energyKwh = 10.0,
        )
        assertNull(record.averageKw)

        val oneHour = record.copy(endMs = record.startMs + 3_600_000L)
        assertEquals(10.0, oneHour.averageKw!!, 0.001)
        assertFalse(oneHour.durationMs < 0)
        assertTrue(oneHour.startMs > 0)
    }

    @Test
    fun `查询窗口按自然日含今天并给出带冒号的时区`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = ZonedDateTime.of(2026, 11, 19, 22, 30, 0, 0, zone).toInstant().toEpochMilli()

        val window = ChargeHistoryWindow.of(now, 30, zone)

        assertEquals("2026-10-21", window.startDate)
        assertEquals("2026-11-19", window.endDate)
        assertEquals("GMT+08:00", window.timeZone)
        // 行程接口用 epoch 秒，不是日期字符串；起点 00:00:00、终点 23:59:59。
        assertEquals(1_792_512_000L, window.startEpochSec)
        assertEquals(1_795_103_999L, window.endEpochSec)
    }

    private companion object {
        const val VIN = "LPAB1234567890626"
    }
}
