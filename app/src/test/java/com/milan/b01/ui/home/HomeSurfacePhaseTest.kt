package com.milan.b01.ui.home

import com.milan.b01.data.StatusMapper
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页只合并控车相位，不能被镜像里的旧车况数值倒灌。 */
class HomeSurfacePhaseTest {

    private val vehicle = Vehicle(vin = "V1", carType = "B01", nickname = "我的 B01")

    @Test
    fun `null snapshot keeps current state`() {
        val current = HomeUiState(vehicle = vehicle, controlMessage = "旧文案")
        assertSame(current, current.withSurfacePhase(null))
    }

    @Test
    fun `snapshot of another vin is ignored`() {
        val current = HomeUiState(vehicle = vehicle, uncertainCommand = "上锁")
        val snapshot = StatusSnapshot(vin = "V2", uncertainLabel = "解锁")
        assertSame(current, current.withSurfacePhase(snapshot))
    }

    @Test
    fun `blank current vin never inherits another account's surface`() {
        // 冷启动/刚换号：首页还没绑定车辆，镜像里可能仍是上一账号的文案与相位。
        val current = HomeUiState(
            vehicle = null,
            controlMessage = "上一个账号的失败文案",
            controlFailed = true,
            uncertainCommand = "上锁",
        )
        val snapshot = StatusSnapshot(
            vin = "V1",
            controlMessage = "已解锁",
            uncertainLabel = null,
            verificationExtraCount = 2,
        )

        assertSame(current, current.withSurfacePhase(snapshot))
    }

    @Test
    fun `only phase fields are replaced`() {
        val verification = VerificationState("解锁", VerificationPhase.WAITING, UnconfirmedReason.NO_CONFIRMATION)
        val current = HomeUiState(
            vehicle = vehicle,
            status = null,
            controlMessage = "旧文案",
            controlFailed = true,
            uncertainCommand = "上锁",
        )
        val snapshot = StatusSnapshot(
            vin = "V1",
            locked = false,
            soc = 12,
            uncertainLabel = null,
            verification = verification,
            verificationExtraCount = 2,
            controlMessage = "已解锁",
            controlFailed = false,
        )

        val merged = current.withSurfacePhase(snapshot)

        assertEquals("已解锁", merged.controlMessage)
        assertEquals(false, merged.controlFailed)
        assertEquals(null, merged.uncertainCommand)
        assertEquals(verification, merged.verification)
        assertEquals(2, merged.verificationExtraCount)
        // 车况数值不跟着镜像走：首页仍等云端帧覆盖。
        assertEquals(null, merged.status)
        assertTrue(merged.vehicle === vehicle)
    }

    @Test
    fun `newer desktop effect flips home status without waiting for polling`() {
        val locked = StatusMapper.map("V1", 1_000L, mapOf("driverDoorLockStatus" to "1"))
            .copy(receivedAtMs = 1_000L)
        val current = HomeUiState(vehicle = vehicle, status = locked)
        val snapshot = StatusSnapshot(
            vin = "V1",
            controlEffect = "解锁",
            controlEffectAtMs = 1_100L,
        )

        val merged = current.withSurfacePhase(snapshot)

        assertEquals(false, merged.status?.locked)
        assertEquals("0", merged.status?.signals?.get("driverDoorLockStatus"))
    }

    @Test
    fun `older effect never overwrites a fresher cloud status`() {
        val unlocked = StatusMapper.map("V1", 2_000L, mapOf("driverDoorLockStatus" to "0"))
            .copy(receivedAtMs = 2_000L)
        val current = HomeUiState(vehicle = vehicle, status = unlocked)
        val snapshot = StatusSnapshot(
            vin = "V1",
            controlEffect = "上锁",
            controlEffectAtMs = 1_000L,
        )

        assertSame(current, current.withSurfacePhase(snapshot))
    }

    @Test
    fun `same phase fields return same instance`() {
        val current = HomeUiState(
            vehicle = vehicle,
            controlMessage = "已解锁",
            uncertainCommand = null,
            verificationExtraCount = 0,
        )
        val snapshot = StatusSnapshot(vin = "V1", controlMessage = "已解锁")
        assertSame(current, current.withSurfacePhase(snapshot))
    }
}
