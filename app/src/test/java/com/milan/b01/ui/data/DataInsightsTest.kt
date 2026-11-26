package com.milan.b01.ui.data

import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 数据页结论层与服务端字段口径的纯函数测试。
 *
 * 这些计算不依赖 Android，也不读系统时钟；时间基准由用例显式传入，
 * 才能在跨月、跨时区时复现“近 7 天”和“较上周”的标签。
 */
class DataInsightsTest {

    private val siteZone = ZoneId.of("Asia/Shanghai")
    private val nowMs = LocalDate.of(2026, 11, 25)
        .atStartOfDay(siteZone)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `周趋势给出最新周 上一周 均值与环比`() {
        val points = listOf(
            EnergyPoint("2026-10-19", 12.8),
            EnergyPoint("2026-10-26", 12.2),
            EnergyPoint("2026-11-02", 11.8),
            EnergyPoint("2026-11-09", 12.4),
            EnergyPoint("2026-11-16", 12.1),
            EnergyPoint("2026-11-23", 11.4),
        )

        val insight = weeklyInsight(points)!!

        assertEquals(11.4, insight.current.value, 1e-6)
        assertEquals(12.1, insight.previous!!.value, 1e-6)
        assertEquals(12.1166, insight.average, 1e-3)
        assertEquals(-0.7, insight.delta!!, 1e-6)
        assertEquals(-5.785, insight.deltaPercent!!, 1e-3)
    }

    @Test
    fun `只有一个周点时只给均值 不给环比`() {
        val insight = weeklyInsight(listOf(EnergyPoint("2026-11-23", 11.4)))!!

        assertNull(insight.previous)
        assertEquals(11.4, insight.average, 1e-6)
        assertNull(insight.delta)
        assertNull(insight.deltaPercent)
    }

    @Test
    fun `空点或坏值不生成结论`() {
        assertNull(weeklyInsight(emptyList()))
        assertNull(weeklyInsight(listOf(EnergyPoint("2026-11-23", Double.NaN))))
    }

    @Test
    fun `近七日窗口覆盖最近七个自然日`() {
        val recent = EnergyReport(
            mileageTrend = listOf(
                EnergyPoint("2026-11-19", 12.0),
                EnergyPoint("2026-11-20", 18.0),
                EnergyPoint("2026-11-21", 9.0),
                EnergyPoint("2026-11-22", 24.0),
                EnergyPoint("2026-11-23", 16.0),
                EnergyPoint("2026-11-24", 11.0),
                EnergyPoint("2026-11-25", 7.0),
            ),
        )

        assertTrue(isRecentSevenDayMileage(recent, nowMs))
        assertEquals("近 7 天里程", mileageWindowTitle(recent, nowMs))
        assertEquals("近 7 天行驶", mileageWindowHeroLabel(recent, nowMs))
    }

    @Test
    fun `接口回退到提车至今时不能继续写近七天`() {
        val older = EnergyReport(
            mileageTrend = listOf(
                EnergyPoint("2026-11-10", 4.0),
                EnergyPoint("2026-11-11", 6.0),
                EnergyPoint("2026-11-12", 3.0),
                EnergyPoint("2026-11-13", 8.0),
                EnergyPoint("2026-11-14", 5.0),
                EnergyPoint("2026-11-15", 7.0),
                EnergyPoint("2026-11-16", 2.0),
            ),
        )

        assertFalse(isRecentSevenDayMileage(older, nowMs))
        assertEquals("最近记录里程", mileageWindowTitle(older, nowMs))
        assertEquals("最近记录行驶", mileageWindowHeroLabel(older, nowMs))
    }

    @Test
    fun `每日里程摘要只汇总已有点 不补缺失日`() {
        val points = listOf(
            EnergyPoint("2026-11-19", 0.0),
            EnergyPoint("2026-11-20", 12.0),
            EnergyPoint("2026-11-21", 18.0),
            EnergyPoint("2026-11-22", 0.0),
            EnergyPoint("2026-11-23", 24.0),
            EnergyPoint("2026-11-24", 7.0),
            EnergyPoint("2026-11-25", 9.0),
        )

        val summary = mileageSummary(points, recentWindow = true)!!

        assertEquals(10.0, summary.averageKm, 1e-6)
        assertEquals(24.0, summary.best.value, 1e-6)
        assertEquals("2026-11-23", summary.best.label)
        assertEquals(5, summary.activeDays)
        assertEquals(7, summary.windowDays)
        assertTrue(summary.recentWindow)
    }

    @Test
    fun `回退窗口的摘要标记为非近七天`() {
        val summary = mileageSummary(
            listOf(EnergyPoint("2026-11-10", 4.0), EnergyPoint("2026-11-16", 2.0)),
            recentWindow = false,
        )!!

        assertEquals(3.0, summary.averageKm, 1e-6)
        assertEquals(2, summary.windowDays)
        assertFalse(summary.recentWindow)
    }

    @Test
    fun `空里程或坏值不生成摘要`() {
        assertNull(mileageSummary(emptyList(), recentWindow = true))
        assertNull(
            mileageSummary(
                listOf(EnergyPoint("2026-11-25", Double.NaN)),
                recentWindow = true,
            ),
        )
    }
}
