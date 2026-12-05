package com.milan.b01.ui.home

import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import com.milan.b01.ui.data.DataUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页折叠摘要只做“一眼判断”，但必须把旧数据/失败状态说清楚。 */
class HomeDataSummaryTest {

    private val capturedAtMs = 1_763_000_000_000L
    private val nowMs = capturedAtMs + 10 * 60_000L
    private val report = EnergyReport(
        averageConsumption = 13.2,
        recentMileageKm = 46.0,
        totalMileageKm = 9_800.0,
        todayMileageKm = 12.0,
        mileageTrend = listOf(
            EnergyPoint("2025-11-07", 5.0),
            EnergyPoint("2025-11-08", 8.0),
            EnergyPoint("2025-11-09", 6.0),
            EnergyPoint("2025-11-10", 7.0),
            EnergyPoint("2025-11-11", 6.0),
            EnergyPoint("2025-11-12", 6.0),
            EnergyPoint("2025-11-13", 8.0),
        ),
        capturedAtMs = capturedAtMs,
    )

    private fun state(
        reportStale: Boolean = false,
        error: String? = null,
    ) = DataUiState(
        report = report,
        reportStale = reportStale,
        error = error,
        nowMs = nowMs,
        loadedAtMs = capturedAtMs,
    )

    @Test
    fun `正常数据摘要只给能耗、近 7 天里程与车辆累计`() {
        val subtitle = dataSubtitle(state())
        assertEquals(
            "13.2 kWh/100km · 近 7 天里程 46 km · 累计 9,800 km",
            subtitle,
        )
        assertTrue("摘要里不应出现更新时间", "更新" !in subtitle)
        assertTrue("摘要里不应再出现今日里程", "今日" !in subtitle)
        assertTrue("摘要里不应再出现充电次数", "充电" !in subtitle)
    }

    @Test
    fun `远端失败保留旧报表时摘要先报刷新失败`() {
        assertEquals(
            "刷新失败 · 13.2 kWh/100km · 近 7 天里程 46 km · 累计 9,800 km",
            dataSubtitle(state(reportStale = true, error = "网络超时")),
        )
    }

    @Test
    fun `只有旧报表没有错误时标成上次数据`() {
        assertEquals(
            "上次数据 · 13.2 kWh/100km · 近 7 天里程 46 km · 累计 9,800 km",
            dataSubtitle(state(reportStale = true)),
        )
    }

    @Test
    fun `还没有数据时提示点开刷新`() {
        assertEquals("点开刷新", dataSubtitle(DataUiState()))
    }
}
