package com.milan.b01.ui.data

import com.milan.b01.data.ChargeSession
import com.milan.b01.data.ControlEventSummary
import com.milan.b01.data.DataStats
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.ServerChargeSession
import com.milan.b01.data.ServerTrip
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数据页可见性纯函数：只验证“有没有其它数据 / 要不要跳过空概览 / 末尾错误提示是否出现”三件事。
 */
class DataPageVisibilityTest {

    private val serverSession = ServerChargeSession(
        vin = "TESTVIN0000000000",
        startMs = 1_000L,
        endMs = 2_000L,
        energyKwh = 12.0,
    )

    @Test
    fun `only server charge records skip the empty overview`() {
        val visibility = dataPageVisibility(
            DataUiState(serverSessions = listOf(serverSession)),
        )

        assertTrue(visibility.hasOtherData)
        assertTrue(visibility.skipOverviewHero)
        assertTrue(visibility.hasAnyData)
    }

    @Test
    fun `only local charge records skip the empty overview`() {
        val visibility = dataPageVisibility(
            DataUiState(
                stats = DataStats(
                    rangeSessions = listOf(
                        ChargeSession(
                            vin = "TESTVIN0000000000",
                            startMs = 1_000L,
                            endMs = 2_000L,
                            startSoc = 20.0,
                            endSoc = 80.0,
                        ),
                    ),
                ),
            ),
        )

        assertTrue(visibility.hasOtherData)
        assertTrue(visibility.skipOverviewHero)
        assertTrue(visibility.hasAnyData)
    }

    @Test
    fun `only control events skip the empty overview`() {
        val visibility = dataPageVisibility(
            DataUiState(controlSummary = ControlEventSummary(climateConfirmed = 1)),
        )

        assertTrue(visibility.hasOtherData)
        assertTrue(visibility.skipOverviewHero)
        assertTrue(visibility.hasAnyData)
    }

    @Test
    fun `energy report keeps the overview`() {
        val visibility = dataPageVisibility(
            DataUiState(report = EnergyReport(averageConsumption = 12.1)),
        )

        assertFalse(visibility.hasOtherData)
        assertFalse(visibility.skipOverviewHero)
        assertTrue(visibility.hasAnyData)
    }

    @Test
    fun `cloud trips without energy numbers skip the empty overview`() {
        val report = EnergyReport(
            serverTrips = listOf(
                ServerTrip(
                    vin = "TESTVIN0000000000",
                    startMs = 1_000L,
                    endMs = 2_000L,
                    distanceKm = 12.0,
                ),
            ),
        )
        val visibility = dataPageVisibility(DataUiState(report = report))

        assertTrue(visibility.hasOtherData)
        assertTrue(visibility.skipOverviewHero)
        assertTrue(visibility.hasAnyData)
    }

    @Test
    fun `empty state has nothing to show`() {
        val visibility = dataPageVisibility(DataUiState())

        assertFalse(visibility.hasOtherData)
        assertFalse(visibility.skipOverviewHero)
        assertFalse(visibility.hasAnyData)
    }
}
