package com.milan.b01.domain

import com.milan.b01.data.CapturedAtSource
import com.milan.b01.data.ConfirmationSource
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.VehicleStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 遥测佐证的门槛：只有“下发前相反 + 快照晚于下发 + 目标状态成立”才能确认。
 * 这里用 1ms 延迟把预算压到测试可接受的时间。
 */
class AdjudicatedTelemetryConfirmationTest {

    @Test
    fun `confirms when a later snapshot matches the target`() = runBlocking {
        val issuedAt = 1_000L
        val snapshots = listOf(car(issuedAt - 100, locked = false), car(issuedAt + 100, locked = true))
        var calls = 0
        val confirmation = AdjudicatedTelemetryConfirmation(
            loadStatus = {
                calls++
                snapshots[calls.coerceAtMost(snapshots.size) - 1]
            },
            budgetMs = 100,
            firstDelayMs = 1,
            intervalMs = 1,
        )

        val receipt = confirmation.confirm("上锁", issuedAt, ControlPreState.MISMATCH)

        assertTrue(receipt is ControlReceipt.Confirmed)
        assertEquals(ConfirmationSource.TELEMETRY, (receipt as ControlReceipt.Confirmed).source)
        assertEquals(2, calls)
    }

    @Test
    fun `does not read telemetry when pre-state is not a mismatch`() = runBlocking {
        var calls = 0
        val confirmation = AdjudicatedTelemetryConfirmation(
            loadStatus = {
                calls++
                car(2_000L, locked = true)
            },
            budgetMs = 100,
        )

        assertNull(confirmation.confirm("上锁", 1_000L, ControlPreState.MATCH))
        assertEquals(0, calls)
    }

    @Test
    fun `ignores snapshots without a server capture time`() = runBlocking {
        val confirmation = AdjudicatedTelemetryConfirmation(
            loadStatus = { car(2_000L, locked = true, capturedAtSource = CapturedAtSource.RECEIVE_TIME_FALLBACK) },
            budgetMs = 20,
            firstDelayMs = 1,
            intervalMs = 1,
        )

        assertNull(confirmation.confirm("上锁", 1_000L, ControlPreState.MISMATCH))
    }

    @Test
    fun `returns at the wall-clock budget even when a status read is stuck`() = runBlocking {
        val confirmation = AdjudicatedTelemetryConfirmation(
            loadStatus = {
                delay(10_000)
                car(2_000L, locked = true)
            },
            budgetMs = 20,
            firstDelayMs = 1,
            intervalMs = 1,
        )

        val startedAt = System.nanoTime()
        assertNull(confirmation.confirm("上锁", 1_000L, ControlPreState.MISMATCH))
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        assertTrue("took ${elapsedMs}ms", elapsedMs < 1_000)
    }

    private fun car(
        capturedAt: Long,
        locked: Boolean?,
        capturedAtSource: CapturedAtSource = CapturedAtSource.SERVER,
    ) = VehicleStatus(
        vin = "VIN-TEST",
        capturedAtMs = capturedAt,
        soc = null,
        rangeKm = null,
        odometerKm = null,
        insideTempC = null,
        gear = null,
        locked = locked,
        chargeState = null,
        chargeRemainMinutes = null,
        speedKmh = null,
        tyrePressures = emptyList(),
        latitude = null,
        longitude = null,
        signals = emptyMap(),
        capturedAtSource = capturedAtSource,
    )
}
