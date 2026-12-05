package com.milan.b01.domain

import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleCapabilities
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCatalogTest {

    @Test
    fun `known abilities can hard block an unsupported command`() {
        val vehicle = car(
            capabilities = VehicleCapabilities(abilities = setOf("seat_heat")),
        )
        val result = ControlCatalog.decide(
            vehicle,
            status(mapOf("roofOpening" to "0")),
            ControlCommands.byLabel("开遮阳帘")!!,
        )

        assertTrue(result is ControlAvailability.Blocked)
        assertEquals(ControlBlockReason.MISSING_ABILITY, (result as ControlAvailability.Blocked).reason)
    }

    @Test
    fun `known rights can hard block an unauthorized command`() {
        val vehicle = car(
            capabilities = VehicleCapabilities(rights = setOf("lock")),
        )
        val spec = ControlCommandSpec(
            id = "400",
            label = "开哨兵",
            requiredRights = setOf("sentry"),
        )

        val result = ControlCatalog.decide(vehicle, null, spec)

        assertTrue(result is ControlAvailability.Blocked)
        assertEquals(ControlBlockReason.MISSING_RIGHT, (result as ControlAvailability.Blocked).reason)
    }

    @Test
    fun `func config counts as a known ability instead of blocking`() {
        // 回归 0.4.56：abilitiesKnown 认 funcConfig，但 hasAbility 只查 abilities，
        // 云端只下发 funcConfig 时会把车本来有的遮阳帘误判成“不支持”。
        val vehicle = car(
            capabilities = VehicleCapabilities(funcConfig = setOf("vehicle.sunshade")),
        )

        val result = ControlCatalog.decide(
            vehicle,
            status(mapOf("roofOpening" to "40")),
            ControlCommands.byLabel("开遮阳帘")!!,
        )

        assertTrue(result is ControlAvailability.Allowed)
    }

    @Test
    fun `module rights count as known rights instead of blocking`() {
        // 同上：rightsKnown 认 moduleRights，hasRight 必须同样认，否则“已知”直接变“没权限”。
        val vehicle = car(
            capabilities = VehicleCapabilities(moduleRights = setOf("module.sentry")),
        )
        val spec = ControlCommandSpec(
            id = "400",
            label = "开哨兵",
            requiredRights = setOf("sentry"),
        )

        val result = ControlCatalog.decide(vehicle, null, spec)

        assertTrue(result is ControlAvailability.Allowed)
    }

    @Test
    fun `missing runtime signal blocks even when ability is declared`() {
        val vehicle = car(
            capabilities = VehicleCapabilities(abilities = setOf("sunshade")),
        )

        val result = ControlCatalog.decide(
            vehicle,
            status(emptyMap()),
            ControlCommands.byLabel("开遮阳帘")!!,
        )

        assertTrue(result is ControlAvailability.Blocked)
        assertEquals(ControlBlockReason.MISSING_SIGNAL, (result as ControlAvailability.Blocked).reason)
    }

    @Test
    fun `rights only do not imply the vehicle lacks a hardware ability`() {
        val vehicle = car(
            capabilities = VehicleCapabilities(rights = setOf("lock", "unlock")),
        )

        val result = ControlCatalog.decide(
            vehicle,
            status(mapOf("roofOpening" to "40")),
            ControlCommands.byLabel("开遮阳帘")!!,
        )

        assertTrue(result is ControlAvailability.Allowed)
    }

    @Test
    fun `system entry block reason ignores signals and only rejects known gaps`() {
        val unsupported = car(capabilities = VehicleCapabilities(funcConfig = setOf("seat_heat")))
        val unknown = car(capabilities = VehicleCapabilities.UNKNOWN)
        val sunshade = ControlCommands.byLabel("开遮阳帘")!!

        assertTrue(ControlCatalog.blockReason(unsupported, sunshade)!!.contains("不支持"))
        // 没有缓存、也没有 roofOpening 信号时，系统入口不能拿信号当拒绝理由。
        assertEquals(null, ControlCatalog.blockReason(unknown, sunshade))
    }

    @Test
    fun `unknown capabilities fall back to signal presence`() {
        val vehicle = car(capabilities = VehicleCapabilities.UNKNOWN)

        val allowed = ControlCatalog.decide(
            vehicle,
            status(mapOf("roofOpening" to "40")),
            ControlCommands.byLabel("开遮阳帘")!!,
        )
        val blocked = ControlCatalog.decide(
            vehicle,
            status(mapOf("sunroofOpening" to "40")),
            ControlCommands.byLabel("开遮阳帘")!!,
        )

        assertTrue(allowed is ControlAvailability.Allowed)
        assertTrue(blocked is ControlAvailability.Blocked)
    }

    private fun car(capabilities: VehicleCapabilities) = Vehicle(
        vin = "VIN-TEST",
        carType = "B01",
        nickname = "我的 B01",
        capabilities = capabilities,
    )

    private fun status(signals: Map<String, String>) = VehicleStatus(
        vin = "VIN-TEST",
        capturedAtMs = 2_000L,
        soc = 55.0,
        rangeKm = 300.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = true,
        chargeState = 0,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = listOf(null, null, null, null),
        latitude = null,
        longitude = null,
        signals = signals,
    )
}
