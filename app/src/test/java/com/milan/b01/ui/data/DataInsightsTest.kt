package com.milan.b01.ui.data

import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 首页数据卡口径的纯函数测试。
 *
 * 这些计算不依赖 Android，也不读系统时钟；时间基准由用例显式传入，
 * 才能在跨月、跨时区时复现“近 7 天 / 最近记录里程”的标签。
 */
class DataInsightsTest {

    private val siteZone = ZoneId.of("Asia/Shanghai")
    private val nowMs = LocalDate.of(2026, 11, 25)
        .atStartOfDay(siteZone)
        .toInstant()
        .toEpochMilli()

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
        assertEquals("近 7 天里程", mileageWindowHeroLabel(recent, nowMs))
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
        assertEquals("最近记录里程", mileageWindowHeroLabel(older, nowMs))
    }
}
