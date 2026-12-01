package com.milan.b01.ui.home

import com.milan.b01.data.EnergyReport
import com.milan.b01.ui.data.DataUiState
import org.junit.Assert.assertEquals
import org.junit.Test

/** 首页折叠摘要只做“一眼判断”，但必须把旧数据/失败状态说清楚。 */
class HomeDataSummaryTest {

    private val capturedAtMs = 1_763_000_000_000L
    private val nowMs = capturedAtMs + 10 * 60_000L
    private val report = EnergyReport(
        averageConsumption = 13.2,
        todayMileageKm = 12.0,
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
    fun `正常数据摘要给能耗、今日里程与更新时间`() {
        assertEquals(
            "13.2 kWh/100km · 今日 12 km · 更新 10 分钟前",
            dataSubtitle(state()),
        )
    }

    @Test
    fun `远端失败保留旧报表时摘要先报刷新失败`() {
        assertEquals(
            "刷新失败 · 13.2 kWh/100km · 今日 12 km · 更新 10 分钟前",
            dataSubtitle(state(reportStale = true, error = "网络超时")),
        )
    }

    @Test
    fun `只有旧报表没有错误时标成上次数据`() {
        assertEquals(
            "上次数据 · 13.2 kWh/100km · 今日 12 km · 更新 10 分钟前",
            dataSubtitle(state(reportStale = true)),
        )
    }
}
