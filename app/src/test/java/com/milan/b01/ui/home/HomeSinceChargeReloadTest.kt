package com.milan.b01.ui.home

import com.milan.b01.data.ChargeState
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.domain.VehicleStatusResult
import com.milan.b01.domain.VehicleStatusSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 车况刷新后是否值得重读本地“自充电后”历史。 */
class HomeSinceChargeReloadTest {

    @Test
    fun `首次读空时补读一次`() {
        var reloaded = false

        reloadSinceChargeIfNeeded(
            result = loaded(charging = false),
            signedOut = false,
            wasCharging = false,
            wasOdometer = 1000.0,
            current = HomeUiState(status = status(charging = false), sinceChargeKm = null),
        ) { reloaded = true }

        assertTrue(reloaded)
    }

    @Test
    fun `已有数值且充电状态未变时不重复扫库`() {
        var reloaded = false

        reloadSinceChargeIfNeeded(
            result = loaded(charging = false),
            signedOut = false,
            wasCharging = false,
            wasOdometer = 1000.0,
            current = HomeUiState(status = status(charging = false), sinceChargeKm = 128.0),
        ) { reloaded = true }

        assertFalse(reloaded)
    }

    @Test
    fun `充电状态翻转时重建基线`() {
        var reloaded = false

        reloadSinceChargeIfNeeded(
            result = loaded(charging = true),
            signedOut = false,
            wasCharging = false,
            wasOdometer = 1000.0,
            current = HomeUiState(status = status(charging = true), sinceChargeKm = 128.0),
        ) { reloaded = true }

        assertTrue(reloaded)
    }

    @Test
    fun `里程表动了就重算`() {
        var reloaded = false

        reloadSinceChargeIfNeeded(
            result = loaded(charging = false),
            signedOut = false,
            wasCharging = false,
            wasOdometer = 1000.0,
            current = HomeUiState(
                status = status(charging = false).copy(odometerKm = 1001.0),
                sinceChargeKm = 128.0,
            ),
        ) { reloaded = true }

        assertTrue(reloaded)
    }

    @Test
    fun `退出登录后不读历史`() {
        var reloaded = false

        reloadSinceChargeIfNeeded(
            result = loaded(charging = false),
            signedOut = true,
            wasCharging = null,
            wasOdometer = 1000.0,
            current = HomeUiState(),
        ) { reloaded = true }

        assertFalse(reloaded)
    }

    private fun loaded(charging: Boolean) = VehicleStatusResult.Loaded(
        VehicleStatusSnapshot(
            vehicle = Vehicle(vin = "TESTVIN0000000001", carType = "B01", nickname = "我的 B01"),
            observed = status(charging),
            effective = status(charging),
        ),
    )

    private fun status(charging: Boolean) = VehicleStatus(
        vin = "TESTVIN0000000001",
        capturedAtMs = 1L,
        soc = 80.0,
        rangeKm = 400.0,
        odometerKm = 1000.0,
        insideTempC = null,
        gear = null,
        locked = true,
        chargeState = if (charging) ChargeState.CHARGING else null,
        chargeRemainMinutes = null,
        speedKmh = null,
        tyrePressures = emptyList(),
        latitude = null,
        longitude = null,
        signals = emptyMap(),
    )
}
