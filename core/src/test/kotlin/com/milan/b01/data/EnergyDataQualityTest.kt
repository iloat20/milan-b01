package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数据完整度判定：这是"数据页显示的到底是谁算的数"的唯一口径。
 *
 * 做成纯函数 + 纯 JVM 测试，是因为它决定文案与是否给出"仅本地"提示；
 * 一旦判错，用户会把本地折算的电耗当成服务端综合能耗去对比。
 */
class EnergyDataQualityTest {

    private fun snapshot(mileageKm: Double?, sessions: List<ChargeSession> = emptyList()) = HistorySnapshot(
        sessions = sessions,
        sinceCharge = null,
        mileageKm = mileageKm,
    )

    private fun session() = ChargeSession(
        vin = "TESTVIN",
        startMs = 1_700_000_000_000L,
        endMs = 1_700_000_000_000L + 30 * 60_000L,
        startSoc = 30.0,
        endSoc = 45.0,
    )

    @Test
    fun `remote with core fields is full`() {
        val report = EnergyReport(averageConsumption = 13.2)
        assertEquals(EnergyDataQuality.REMOTE_FULL, energyDataQuality(report, snapshot(123.4)))
    }

    @Test
    fun `remote with only mileage is still full`() {
        val report = EnergyReport(totalMileageKm = 1200.0)
        assertEquals(EnergyDataQuality.REMOTE_FULL, energyDataQuality(report, null))
    }

    @Test
    fun `remote without core fields is partial`() {
        val report = EnergyReport(
            weeklyTrend = listOf(EnergyPoint("2026-11-09", 12.4, "2026-11-15")),
            rankLabel = "超过 62% 车主",
        )
        assertEquals(EnergyDataQuality.REMOTE_PARTIAL, energyDataQuality(report, snapshot(123.4)))
        assertFalse(EnergyDataQuality.REMOTE_PARTIAL.isLocalOnly)
    }

    @Test
    fun `remote failure with local samples is local only`() {
        assertEquals(EnergyDataQuality.LOCAL_ONLY, energyDataQuality(null, snapshot(123.4)))
        assertTrue(EnergyDataQuality.LOCAL_ONLY.isLocalOnly)
    }

    @Test
    fun `remote failure without local samples is empty`() {
        assertEquals(EnergyDataQuality.EMPTY, energyDataQuality(null, snapshot(null)))
        assertEquals(EnergyDataQuality.EMPTY, energyDataQuality(null, null))
        assertTrue(EnergyDataQuality.EMPTY.isLocalOnly)
    }

    @Test
    fun `a charge session alone counts as local data`() {
        // 里程表不可用（没读到位）但有一次充电记录，仍然算"有本地数据"。
        assertEquals(EnergyDataQuality.LOCAL_ONLY, energyDataQuality(null, snapshot(null, listOf(session()))))
    }
}
