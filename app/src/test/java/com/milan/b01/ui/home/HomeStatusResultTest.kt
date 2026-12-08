package com.milan.b01.ui.home

import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import com.milan.b01.domain.VehicleStatusResult
import com.milan.b01.domain.VehicleStatusSnapshot
import com.milan.b01.protocol.CommandKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 车况结果 → 首页状态的字段保留/清空规则。 */
class HomeStatusResultTest {

    @Test
    fun `成功时写云端状态并从镜像补裁决字段`() {
        val oldStatus = status(soc = 40.0)
        val newStatus = status(soc = 66.0, capturedAtMs = 22L)
        val verification = VerificationState("锁车", VerificationPhase.WAITING)
        val mirror = StatusSnapshot(
            uncertainLabel = "空调",
            verification = verification,
            verificationExtraCount = 2,
            controlMessage = "镜像里的控车结果",
            controlFailed = true,
        )

        val state = HomeUiState(
            loading = true,
            refreshing = true,
            vehicle = vehicle(),
            status = oldStatus,
            controlMessage = "当前页面自己的提示",
            controlFailed = false,
        ).afterStatusResult(
            VehicleStatusResult.Loaded(
                VehicleStatusSnapshot(
                    vehicle = vehicle(nickname = "新名字"),
                    observed = newStatus,
                    effective = newStatus,
                ),
            ),
            mirror,
        )

        assertEquals(newStatus, state.status)
        assertEquals("新名字", state.vehicle?.nickname)
        assertEquals(22L, state.updatedAtMs)
        assertEquals(HomeStatusSource.CLOUD, state.statusSource)
        assertNull(state.error)
        assertEquals("空调", state.uncertainCommand)
        assertEquals(verification, state.verification)
        assertEquals(2, state.verificationExtraCount)
        // 页面自己的提示优先；镜像只在本地没有时才补，避免旧进程文案覆盖当前操作。
        assertEquals("当前页面自己的提示", state.controlMessage)
        assertEquals(false, state.controlFailed)
    }

    @Test
    fun `成功时本地没有提示才采用镜像提示`() {
        val state = HomeUiState(controlMessage = null).afterStatusResult(
            VehicleStatusResult.Loaded(
                VehicleStatusSnapshot(vehicle(), status(), status()),
            ),
            StatusSnapshot(controlMessage = "镜像提示", controlFailed = true),
        )

        assertEquals("镜像提示", state.controlMessage)
        assertTrue(state.controlFailed)
    }

    @Test
    fun `未登录清空车辆状态与控车标记`() {
        val state = HomeUiState(
            vehicle = vehicle(),
            status = status(),
            uncertainCommand = "空调",
            verification = VerificationState("锁车", VerificationPhase.WAITING),
            controlMessage = "上一条",
            controlFailed = true,
            runningCommand = CommandKey.parse("锁车"),
            pendingCommand = null,
        ).afterStatusResult(VehicleStatusResult.NotLoggedIn)

        assertNull(state.vehicle)
        assertNull(state.status)
        assertNull(state.uncertainCommand)
        assertNull(state.verification)
        assertNull(state.controlMessage)
        assertEquals("登录已失效，请重新登录", state.error)
        assertEquals(0L, state.updatedAtMs)
    }

    @Test
    fun `无车清空上一台车但保留错误文案`() {
        val state = HomeUiState(
            vehicle = vehicle(),
            status = status(),
            runningCommand = CommandKey.parse("锁车"),
        ).afterStatusResult(VehicleStatusResult.NoVehicle("账号下没有可用的车辆"))

        assertNull(state.vehicle)
        assertNull(state.status)
        assertNull(state.runningCommand)
        assertEquals("账号下没有可用的车辆", state.error)
    }

    @Test
    fun `网络失败保留上一份车况只展示错误`() {
        val oldStatus = status(soc = 55.0)
        val state = HomeUiState(
            vehicle = vehicle(),
            status = oldStatus,
            controlMessage = "正在执行",
            controlFailed = false,
        ).afterStatusResult(VehicleStatusResult.Failed("网络超时"))

        assertEquals(oldStatus, state.status)
        assertEquals("网络超时", state.error)
        assertEquals("正在执行", state.controlMessage)
    }

    private fun vehicle(nickname: String = "我的 B01") = Vehicle(
        vin = "TESTVIN0000000001",
        carType = "B01",
        nickname = nickname,
    )

    private fun status(soc: Double = 80.0, capturedAtMs: Long = 1L) = VehicleStatus(
        vin = "TESTVIN0000000001",
        capturedAtMs = capturedAtMs,
        soc = soc,
        rangeKm = 400.0,
        odometerKm = 1000.0,
        insideTempC = null,
        gear = null,
        locked = true,
        chargeState = null,
        chargeRemainMinutes = null,
        speedKmh = null,
        tyrePressures = emptyList(),
        latitude = null,
        longitude = null,
        signals = emptyMap(),
    )
}
