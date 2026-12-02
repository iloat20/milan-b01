package com.milan.b01.ui.data

import com.milan.b01.data.ChargeSession
import com.milan.b01.data.DataStats
import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.ControlEnergyKind
import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventView
import com.milan.b01.data.HistorySnapshot
import com.milan.b01.data.MileageAlignment
import com.milan.b01.data.ServerChargeKind
import com.milan.b01.data.ServerChargeSession
import com.milan.b01.domain.EnergyReportResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UseCase 结果 → 界面状态。
 *
 * 这段映射以前散在 `DataViewModel.refresh()` 的两个 `update {}` 里，谁覆盖谁只能靠读代码推。
 * 现在它是纯函数：给定"上一轮状态 + 本轮结果"，输出必须唯一，所以能逐条断言。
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
        serverChargeSessions: List<ServerChargeSession>? = null,
        chargeHistoryError: String? = null,
    ) = EnergyReportResult(
        vin = vin,
        report = report,
        snapshot = snapshot,
        rangeDays = 30,
        nowMs = now,
        quality = quality,
        serverChargeSessions = serverChargeSessions,
        chargeHistoryError = chargeHistoryError,
        localError = localError,
        remoteError = remoteError,
        noVehicleSelected = noVehicleSelected,
    )

    @Test
    fun `successful refresh replaces every field and clears the error`() {
        val previous = DataUiState(
            isLoading = true,
            error = "旧错误",
            stats = DataStats(rangeSessions = listOf(session(1))),
        )
        val next = result(
            report = EnergyReport(averageConsumption = 13.0),
            snapshot = snapshot(120.0),
        ).toUiState(previous)

        assertEquals(false, next.isLoading)
        assertEquals(VIN, next.vin)
        assertEquals(13.0, next.report?.averageConsumption)
        assertEquals(30, next.windowDays)
        assertEquals(now, next.nowMs)
        assertEquals(EnergyDataQuality.REMOTE_FULL, next.sourceQuality)
        assertNull(next.error)
        // 本地快照为空列表，因此列表被"新值"覆盖而不是保留旧值——这一点容易写反。
        assertTrue(next.stats.rangeSessions.isEmpty())
        assertTrue(next.stats.rangeSessions.isEmpty())
    }

    @Test
    fun `stats are recomputed once from the new sessions`() {
        // 一次充电落在窗口内：只记录会话条数，不产出电量或电费。
        val next = result(
            report = EnergyReport(averageConsumption = 13.0),
            snapshot = snapshot(120.0).copy(
                sessions = listOf(
                    ChargeSession(
                        vin = VIN,
                        startMs = now - DAY_MS,
                        endMs = now - DAY_MS + 30 * 60_000L,
                        startSoc = 30.0,
                        endSoc = 40.0,
                    ),
                ),
            ),
        ).toUiState(DataUiState())

        assertEquals(1, next.stats.rangeSessions.size)
        assertEquals(now, next.nowMs)
    }

    @Test
    fun `remote failure keeps the previous report and marks local only`() {
        val previous = DataUiState(
            report = EnergyReport(averageConsumption = 15.0),
            stats = DataStats(rangeSessions = listOf(session(2))),
        )
        val next = result(
            report = null,
            snapshot = snapshot(90.0),
            quality = EnergyDataQuality.LOCAL_ONLY,
            remoteError = "网络超时",
        ).toUiState(previous)

        assertEquals(15.0, next.report?.averageConsumption)
        assertEquals(EnergyDataQuality.LOCAL_ONLY, next.sourceQuality)
        // 旧报表必须明确标成“上次成功”，不能借用本轮的 LOCAL_ONLY 标签。
        assertTrue(next.reportStale)
        assertEquals("网络超时", next.error)
        assertEquals(false, next.isLoading)
    }

    @Test
    fun `local failure keeps the previous local records and reports the local error first`() {
        val previous = DataUiState(
            stats = DataStats(rangeSessions = listOf(session(4))),
            windowDays = 30,
        )
        val next = result(
            report = EnergyReport(averageConsumption = 12.0),
            snapshot = null,
            localError = "本地充电记录读取失败",
            remoteError = "网络超时",
        ).toUiState(previous)

        // 本地失败优先于远端失败：先说清本地记录为什么缺。
        assertEquals("本地充电记录读取失败", next.error)
        assertTrue(next.errorFromLocal)
        assertEquals(1, next.stats.rangeSessions.size)
        assertEquals(30, next.windowDays)
        // 远端拿到了核心字段，来源仍然是服务端。
        assertEquals(EnergyDataQuality.REMOTE_FULL, next.sourceQuality)
    }

    @Test
    fun `server charge history replaces its own list without touching local sessions`() {
        val previous = DataUiState(
            stats = DataStats(rangeSessions = listOf(session(1))),
            serverSessions = listOf(serverSession(1700000000000L, 12.0)),
            serverSessionsError = "旧错误",
        )
        val next = result(
            snapshot = snapshot(120.0).copy(sessions = listOf(session(2))),
            serverChargeSessions = listOf(serverSession(1800000000000L, 30.0)),
            chargeHistoryError = "充电历史超时",
        ).toUiState(previous)

        assertEquals(1, next.serverSessions.size)
        assertEquals(30.0, next.serverSessions[0].energyKwh, 0.001)
        assertEquals("充电历史超时", next.serverSessionsError)
        // 本地会话是另一条数据源，不能被服务端结果覆盖或清空。
        assertEquals(1, next.stats.rangeSessions.size)
    }

    @Test
    fun `server charge failure keeps the previous server records and reports its own error`() {
        val previous = DataUiState(
            serverSessions = listOf(serverSession(1700000000000L, 12.0)),
            serverSessionsError = null,
        )
        val next = result(
            serverChargeSessions = null,
            chargeHistoryError = "接口无权限",
        ).toUiState(previous)

        assertEquals(1, next.serverSessions.size)
        assertEquals("接口无权限", next.serverSessionsError)
        // 充电历史失败不能把能耗页的主错误改成它。
        assertNull(next.error)
    }

    @Test
    fun `switching vin drops the previous vehicle report and local records`() {
        val previous = DataUiState(
            vin = "VIN-A",
            report = EnergyReport(totalMileageKm = 6120.0),
            stats = DataStats(rangeSessions = listOf(session(1))),
            rawFieldsVisible = true,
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
        assertTrue(next.stats.rangeSessions.isEmpty())
        // 换车后的空状态不能标成“上次成功的旧报表”。
        assertEquals(false, next.reportStale)
        assertEquals("VIN-B", next.vin)
        // 换车不能把上一台车的“展开原始字段/已加载时间”带过去。
        assertFalse(next.rawFieldsVisible)
        assertEquals(0L, next.loadedAtMs)
    }

    @Test
    fun `no vehicle selected resets to an empty state`() {
        val previous = DataUiState(
            isLoading = true,
            stats = DataStats(rangeSessions = listOf(session(3))),
        )
        val next = result(noVehicleSelected = true, quality = EnergyDataQuality.EMPTY, vin = "").toUiState(previous)

        assertEquals("尚未选择车辆", next.error)
        assertEquals(false, next.isLoading)
        assertEquals(EnergyDataQuality.EMPTY, next.sourceQuality)
        assertTrue(next.stats.rangeSessions.isEmpty())
        assertNull(next.report)
    }

    @Test
    fun `control events become a summary on the state`() {
        val snapshot = HistorySnapshot(
            sessions = emptyList(),
            sinceCharge = null,
            mileageKm = 6120.0,
            controlEvents = listOf(
                ControlEventView(1L, "开空调", ControlEnergyKind.CLIMATE, ControlEventOutcome.CONFIRMED, now),
                ControlEventView(2L, "开哨兵", ControlEnergyKind.SENTRY, ControlEventOutcome.UNCONFIRMED, now - 60_000L),
            ),
        )

        val next = result(report = EnergyReport(averageConsumption = 13.0), snapshot = snapshot)
            .toUiState(DataUiState())

        assertEquals(1, next.controlSummary.climateConfirmed)
        assertEquals(1, next.controlSummary.sentryUnconfirmed)
        assertEquals(2, next.controlSummary.total)
    }

    @Test
    fun `mileage cross check keeps both readings and flags divergence`() {
        val next = result(
            report = EnergyReport(totalMileageKm = 6105.0, capturedAtMs = now),
        ).toUiState(
            previous = DataUiState(),
            vehicleOdometerKm = 6120.0,
            vehicleOdometerAtMs = now - 60_000L,
        )

        assertEquals(MileageAlignment.DIVERGENT, next.mileage.status)
        assertEquals(15.0, next.mileage.deltaKm!!, 0.001)
        assertEquals(6120.0, next.mileage.vehicleKm!!, 0.001)
        assertEquals(6105.0, next.mileage.serverKm!!, 0.001)
    }

    @Test
    fun `mileage cross check refuses a verdict when readings are far apart in time`() {
        val next = result(
            report = EnergyReport(totalMileageKm = 6105.0, capturedAtMs = now),
        ).toUiState(
            previous = DataUiState(),
            vehicleOdometerKm = 6120.0,
            vehicleOdometerAtMs = now - 60 * 60_000L,
        )

        assertEquals(MileageAlignment.NOT_ALIGNED, next.mileage.status)
    }

    @Test
    fun `mileage cross check reports single source when the app has no reading`() {
        val next = result(
            report = EnergyReport(totalMileageKm = 6105.0, capturedAtMs = now),
        ).toUiState(previous = DataUiState())

        assertEquals(MileageAlignment.SINGLE_SOURCE, next.mileage.status)
        assertEquals(6105.0, next.mileage.serverKm!!, 0.001)
    }

    private fun session(id: Int) = ChargeSession(
        vin = VIN,
        startMs = now - id * 60_000L,
        endMs = now - id * 60_000L + 30 * 60_000L,
        startSoc = 30.0,
        endSoc = 40.0,
    )

    private fun serverSession(startMs: Long, energyKwh: Double) = ServerChargeSession(
        vin = VIN,
        startMs = startMs,
        endMs = startMs + 60 * 60_000L,
        energyKwh = energyKwh,
        kind = ServerChargeKind.DC,
    )

    private companion object {
        const val VIN = "LPAB1234567890626"
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
