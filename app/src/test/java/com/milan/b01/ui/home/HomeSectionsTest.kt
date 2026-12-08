package com.milan.b01.ui.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h900dp-mdpi", application = Application::class)
class HomeSectionsTest {

    @get:Rule
    val compose = createComposeRule()

    private val status = VehicleStatus(
        vin = "TESTVIN0000000000",
        capturedAtMs = 0L,
        soc = 62.0,
        rangeKm = 380.0,
        odometerKm = 12_000.0,
        insideTempC = 22.0,
        gear = "P",
        locked = true,
        chargeState = null,
        chargeRemainMinutes = null,
        speedKmh = 0.0,
        tyrePressures = emptyList(),
        latitude = null,
        longitude = null,
        signals = mapOf(
            "acSwitch" to "1",
            "acSetting" to "24",
            "bbcmBackDoorStatus" to "0",
            "hoodStatus" to "0",
            "lbcmDriverDoorStatus" to "0",
            "rbcmDriverDoorStatus" to "0",
            "lbcmLeftRearDoorStatus" to "0",
            "rbcmRightRearDoorStatus" to "0",
            "driverWindowStatus" to "0",
            "rightFrontWindowStatus" to "0",
            "leftRearWindowStatus" to "0",
            "rightRearWindowStatus" to "0",
        ),
    )

    private fun setContent() {
        compose.setContent {
            Box(Modifier.requiredWidth(320.dp)) {
                HomeSections(
                    status = status,
                    gate = ControlGate.Open,
                    wide = false,
                    onControl = {},
                )
            }
        }
    }

    @Test
    fun `默认只显示折叠行，不展开卡片`() {
        setContent()

        compose.onNodeWithText("空调运行中").assertDoesNotExist()
        compose.onNodeWithText("充电功率").assertDoesNotExist()
        compose.onNodeWithText("位置").assertExists()
    }

    @Test
    fun `车辆状态行不再显示自充电后里程`() {
        setContent()

        compose.onNodeWithText("自充电后", substring = true).assertDoesNotExist()
    }

    @Test
    fun `展开一条会收起另一条`() {
        setContent()

        compose.onNodeWithText("空调").performClick()
        compose.onNodeWithText("空调运行中").assertExists()

        compose.onNodeWithText("充电").performClick()
        compose.onNodeWithText("解锁充电枪").assertExists()
        compose.onNodeWithText("空调运行中").assertDoesNotExist()
    }

    @Test
    fun `展开车辆状态后只显示胎压`() {
        setContent()

        compose.onNodeWithText("车辆状态").performClick()
        compose.onNodeWithText("胎压").assertExists()
        compose.onNodeWithText("车速").assertDoesNotExist()
        compose.onNodeWithText("挡位", substring = true).assertDoesNotExist()
        compose.onNodeWithText("原始信号", substring = true).assertExists()
        compose.onNodeWithText("复制").assertExists()
    }
}
