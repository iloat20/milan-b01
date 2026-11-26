package com.milan.b01.ui.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 信息卡真的被渲染一遍：电量/续航是两段独立文本，SOC 进度条在 draw 阶段读动画值。
 * 这条路径一旦写错，组合当场就会抛，而不是等真机上看到一条不动的灰条。
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class StatusHeroRenderTest {

    @get:Rule
    val compose = createComposeRule()

    private fun status(soc: Double?, rangeKm: Double?) = VehicleStatus(
        vin = "TESTVIN0000000000",
        capturedAtMs = 0L,
        soc = soc,
        rangeKm = rangeKm,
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
        signals = emptyMap(),
    )

    private fun setContent(status: VehicleStatus) {
        compose.setContent {
            MilanTheme {
                Box(Modifier.width(320.dp).fillMaxWidth()) {
                    StatusHero(status)
                }
            }
        }
    }

    @Test
    fun `有电量时画出数字与续航`() {
        setContent(status(soc = 99.0, rangeKm = 502.0))
        compose.onNodeWithText("99").assertIsDisplayed()
        compose.onNodeWithText("502").assertIsDisplayed()
    }

    @Test
    fun `电量缺失时显示占位符而不是 0`() {
        setContent(status(soc = null, rangeKm = null))
        // 电量与续航两处都会显示 "--"，只验"至少一个占位符在"，不按节点数断言。
        compose.onAllNodesWithText("--", substring = true).onFirst().assertIsDisplayed()
    }
}
