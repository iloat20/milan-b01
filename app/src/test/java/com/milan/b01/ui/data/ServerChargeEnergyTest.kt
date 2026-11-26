package com.milan.b01.ui.data

import com.milan.b01.data.ServerChargeKind
import com.milan.b01.data.ServerChargeSession
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 服务端充电总量只求一次：合并页的“充电记录”卡读同一个 state 派生值。
 *
 * 0.3.88 删除充电摘要卡后，次数与最近一次已无消费方；这里只锁电量求和。
 */
class ServerChargeEnergyTest {

    @Test
    fun `summary sums metered energy once`() {
        val old = session(startMs = 1_759_000_000_000L, energyKwh = 7.5, kind = ServerChargeKind.AC)
        val latest = session(startMs = 1_760_000_000_000L, energyKwh = 31.2, kind = ServerChargeKind.DC)

        assertEquals(38.7, sumServerChargeEnergy(listOf(old, latest)), 1e-6)
    }

    @Test
    fun `empty history has zero energy`() {
        assertEquals(0.0, sumServerChargeEnergy(emptyList()), 1e-6)
    }

    @Test
    fun `state recomputes energy after copy`() {
        val state = DataUiState(serverSessions = listOf(session(1_760_000_000_000L, 12.0)))
        assertEquals(12.0, state.serverChargeEnergyKwh, 1e-6)

        val next = state.copy(serverSessions = listOf(session(1_760_000_000_000L, 7.5)))
        assertEquals(7.5, next.serverChargeEnergyKwh, 1e-6)
    }

    private fun session(
        startMs: Long,
        energyKwh: Double,
        kind: ServerChargeKind = ServerChargeKind.DC,
    ) = ServerChargeSession(
        vin = VIN,
        startMs = startMs,
        endMs = startMs + 60 * 60_000L,
        energyKwh = energyKwh,
        kind = kind,
    )

    private companion object {
        const val VIN = "LPAB1234567890626"
    }
}
