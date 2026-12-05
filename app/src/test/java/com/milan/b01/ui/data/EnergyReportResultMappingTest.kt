package com.milan.b01.ui.data

import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.HistorySnapshot
import com.milan.b01.domain.EnergyReportResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UseCase 结果 → 首页数据卡状态。
 *
 * 全屏数据页删除后，这里只锁首页真正读取的字段：报表、旧报表标记与错误。
 */
class EnergyReportResultMappingTest {

    private val now = 1_700_000_000_000L

    private fun snapshot(mileageKm: Double?) = HistorySnapshot(
        sessions = emptyList(),
        sinceCharge = null,
        mileageKm = mileageKm,
    )

    private fun result(
        report: EnergyReport? = null,
        snapshot: HistorySnapshot? = null,
        quality: EnergyDataQuality = EnergyDataQuality.REMOTE_FULL,
        localError: String? = null,
        remoteError: String? = null,
        noVehicleSelected: Boolean = false,
        vin: String = VIN,
    ) = EnergyReportResult(
        vin = vin,
        report = report,
        snapshot = snapshot,
        rangeDays = 30,
        nowMs = now,
        quality = quality,
        localError = localError,
        remoteError = remoteError,
        noVehicleSelected = noVehicleSelected,
    )

    @Test
    fun `successful refresh replaces the report and clears the error`() {
        val previous = DataUiState(
            isLoading = true,
            error = "旧错误",
        )
        val next = result(
            report = EnergyReport(averageConsumption = 13.0),
            snapshot = snapshot(120.0),
        ).toUiState(previous)

        assertEquals(false, next.isLoading)
        assertEquals(VIN, next.vin)
        assertEquals(13.0, next.report?.averageConsumption)
        assertEquals(now, next.nowMs)
        assertNull(next.error)
    }

    @Test
    fun `remote failure keeps the previous report and marks it stale`() {
        val previous = DataUiState(
            report = EnergyReport(averageConsumption = 15.0),
        )
        val next = result(
            report = null,
            snapshot = snapshot(90.0),
            quality = EnergyDataQuality.LOCAL_ONLY,
            remoteError = "网络超时",
        ).toUiState(previous)

        assertEquals(15.0, next.report?.averageConsumption)
        // 旧报表必须明确标成“上次成功”，不能借用本轮的错误标签。
        assertTrue(next.reportStale)
        assertEquals("网络超时", next.error)
        assertEquals(false, next.isLoading)
    }

    @Test
    fun `local failure reports the local error first`() {
        val previous = DataUiState(
            report = EnergyReport(averageConsumption = 14.0),
        )
        val next = result(
            report = EnergyReport(averageConsumption = 12.0),
            snapshot = null,
            localError = "本地充电记录读取失败",
            remoteError = "网络超时",
        ).toUiState(previous)

        // 本地失败优先于远端失败：先说清本地记录为什么缺。
        assertEquals("本地充电记录读取失败", next.error)
        assertEquals(12.0, next.report?.averageConsumption)
    }

    @Test
    fun `switching vin drops the previous vehicle report`() {
        val previous = DataUiState(
            vin = "VIN-A",
            report = EnergyReport(totalMileageKm = 6120.0),
            loadedAtMs = 123L,
        )
        val next = result(
            vin = "VIN-B",
            report = null,
            snapshot = null,
            quality = EnergyDataQuality.LOCAL_ONLY,
            remoteError = "网络超时",
        ).toUiState(previous)

        assertNull(next.report)
        assertEquals(false, next.reportStale)
        assertEquals("VIN-B", next.vin)
    }

    @Test
    fun `no vehicle selected resets to an empty state`() {
        val previous = DataUiState(isLoading = true)
        val next = result(noVehicleSelected = true, quality = EnergyDataQuality.EMPTY, vin = "").toUiState(previous)

        assertEquals("尚未选择车辆", next.error)
        assertEquals(false, next.isLoading)
        assertNull(next.report)
    }

    private companion object {
        const val VIN = "LPAB1234567890626"
    }
}
