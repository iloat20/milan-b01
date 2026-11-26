package com.milan.b01.ui.data

import com.milan.b01.data.ServerChargeKind
import com.milan.b01.data.ServerChargeSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 充电习惯只对服务端记录做“总量 ÷ 次数/时长”与时段计数，不依赖 Android。
 */
class ChargingInsightsTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `充电习惯给出均值 快慢充结构与时段分布`() {
        val sessions = listOf(
            session("2026-11-20T23:30", 6.0, 30.0, ServerChargeKind.AC),
            session("2026-11-23T14:00", 0.6667, 25.0, ServerChargeKind.DC),
            session("2026-11-24T00:30", 5.5, 28.0, ServerChargeKind.AC),
            session("2026-11-25T12:20", 0.5833, 22.0, ServerChargeKind.DC),
            session("2026-11-25T19:10", 2.0, 10.0, ServerChargeKind.UNKNOWN),
        )

        val summary = chargingHabitSummary(sessions, zone)!!

        assertEquals(5, summary.count)
        assertEquals(115.0, summary.totalEnergyKwh, 1e-6)
        assertEquals(23.0, summary.averageEnergyKwh, 1e-6)
        assertEquals(10_620_000L, summary.averageDurationMs)
        assertEquals(6.0, summary.averageIntervalDays!!, 1e-6)
        // 快慢充分开算功率：慢充 58 kWh / 11.5 h，快充 47 kWh / 1.25 h。
        assertEquals(5.043, summary.acAverageKw!!, 1e-3)
        assertEquals(37.6, summary.dcAverageKw!!, 1e-3)
        assertEquals(2, summary.acCount)
        assertEquals(58.0, summary.acEnergyKwh, 1e-6)
        assertEquals(2, summary.dcCount)
        assertEquals(47.0, summary.dcEnergyKwh, 1e-6)
        assertEquals(1, summary.unknownCount)
        assertEquals(4, summary.chargingDays)
        assertEquals(30.0, summary.largestSession.energyKwh, 1e-6)
        assertEquals(
            listOf(
                ChargingTimeBucket("夜间", 1),
                ChargingTimeBucket("上午", 0),
                ChargingTimeBucket("下午", 2),
                ChargingTimeBucket("晚间", 2),
            ),
            summary.timeBuckets,
        )
    }

    @Test
    fun `同一天多次充电只算一个充电日`() {
        val sessions = listOf(
            session("2026-11-25T08:00", 1.0, 10.0, ServerChargeKind.AC),
            session("2026-11-25T20:00", 1.0, 12.0, ServerChargeKind.DC),
        )

        assertEquals(1, chargingHabitSummary(sessions, zone)!!.chargingDays)
    }

    @Test
    fun `空记录不生成充电习惯 零时长不给平均功率`() {
        assertNull(chargingHabitSummary(emptyList(), zone))

        val zeroDuration = ServerChargeSession(
            vin = "LPAB1234567890626",
            startMs = at("2026-11-25T10:00"),
            endMs = at("2026-11-25T10:00"),
            energyKwh = 10.0,
            kind = ServerChargeKind.DC,
        )
        val summary = chargingHabitSummary(listOf(zeroDuration), zone)!!
        assertNull(summary.dcAverageKw)
        assertEquals(0L, summary.averageDurationMs)
        // 窗口 30 天、1 次：平均间隔 30 天/次；界面在只有一次记录时不展示习惯卡。
        assertEquals(30.0, summary.averageIntervalDays!!, 1e-6)
    }

    @Test
    fun `平均间隔不足一天换成小时文案`() {
        assertEquals("—", intervalText(null))
        assertEquals("约 12 小时/次", intervalText(0.5))
        assertEquals("3 天/次", intervalText(3.0))
    }

    private fun session(
        start: String,
        hours: Double,
        energy: Double,
        kind: ServerChargeKind,
    ): ServerChargeSession {
        val startMs = at(start)
        return ServerChargeSession(
            vin = "LPAB1234567890626",
            startMs = startMs,
            endMs = startMs + (hours * 3_600_000.0).toLong(),
            energyKwh = energy,
            kind = kind,
        )
    }

    private fun at(value: String): Long =
        LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()
}
