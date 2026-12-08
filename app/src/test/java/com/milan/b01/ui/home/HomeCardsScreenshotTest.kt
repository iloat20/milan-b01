package com.milan.b01.ui.home

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.milan.b01.data.ChargeState
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 首页卡片视觉核对：把真实数据形态渲染成 PNG，供人眼比对（不做像素断言）。
 *
 * 与 [HomeMoreSectionsScreenshotTest] 同一套渲染方式，覆盖充电 / 空调 / 胎压 / 车身四张卡。
 * 位置卡依赖地图 SDK 加载，不在这里渲染。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h900dp-mdpi", application = Application::class)
class HomeCardsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `充电卡-充电中`() {
        render("charge-card-360dp.png") {
            ChargeCard(
                status = status(
                    chargeState = ChargeState.CHARGING,
                    signals = mapOf(
                        "chargePower" to "7.2",
                        "batteryVoltage" to "398",
                        "batteryTemp" to "31",
                    ),
                ),
                vehicle = null,
                gate = ControlGate.Open,
                wide = false,
                onControl = {},
            )
        }
    }

    @Test
    fun `空调卡-制热中`() {
        render("climate-card-360dp.png") {
            ClimateCard(
                status = status(
                    insideTempC = 18.5,
                    signals = mapOf(
                        "acSwitch" to "1",
                        "acSetting" to "23.5",
                        "acAirVolume" to "3",
                        "acOperateMode" to "auto",
                        "climateMode" to "hot",
                        "recirculationMode" to "in",
                        "windshieldDefrost" to "0",
                    ),
                ),
                gate = ControlGate.Open,
                onControl = {},
            )
        }
    }

    @Test
    fun `胎压卡-正常`() {
        render("tyre-card-360dp.png") {
            // TyreSummary 自带标题，这里只套卡，不再加 HomeCardHead。
            MilanCard(padding = HomeDensity.card) {
                TyreSummary(status = status())
            }
        }
    }

    @Test
    fun `车身卡-车窗未关`() {
        render("body-card-360dp.png") {
            BodySection(
                status = status(
                    locked = false,
                    signals = mapOf(
                        "bbcmBackDoorStatus" to "1",
                        "driverWindowStatus" to "open",
                        "leftFrontWindowPercent" to "30%",
                    ),
                ),
                vehicle = null,
                gate = ControlGate.Open,
                wide = false,
                onControl = {},
            )
        }
    }

    @Test
    fun `状态主卡-未充电`() {
        render("hero-card-360dp.png") {
            StatusHero(status = status(locked = false), pendingVerification = false)
        }
    }

    @Test
    fun `快捷控制-四键`() {
        render("quick-controls-360dp.png") {
            QuickControls(status = status(), gate = ControlGate.Open, onControl = {})
        }
    }

    @Test
    fun `车辆卡-已驻车`() {
        render("vehicle-card-360dp.png") { VehicleFacts(status = status()) }
    }

    @Test
    fun `位置卡-未定位`() {
        render("location-unlocated-360dp.png") { LocationCard(status = status()) }
    }

    private fun render(name: String, content: @Composable () -> Unit) {
        compose.setContent {
            MilanTheme {
                Surface(color = MilanBackground) {
                    Box(Modifier.fillMaxWidth().background(MilanBackground).padding(8.dp)) {
                        content()
                    }
                }
            }
        }
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] $name ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    private fun status(
        chargeState: Int? = ChargeState.IDLE,
        soc: Double? = 78.0,
        rangeKm: Double? = 412.0,
        insideTempC: Double? = 21.5,
        locked: Boolean? = true,
        tyrePressures: List<Double?> = listOf(2.4, 2.4, 2.3, 2.3),
        signals: Map<String, String> = emptyMap(),
    ) = VehicleStatus(
        vin = "TESTVIN0000000001",
        capturedAtMs = 1_796_011_200_000L,
        soc = soc,
        rangeKm = rangeKm,
        odometerKm = 9_800.0,
        insideTempC = insideTempC,
        gear = "P",
        locked = locked,
        chargeState = chargeState,
        chargeRemainMinutes = if (chargeState == ChargeState.CHARGING) 48.0 else null,
        speedKmh = 0.0,
        tyrePressures = tyrePressures,
        latitude = null,
        longitude = null,
        signals = signals,
    )

    private fun outputDir(): File = File("build/reports/screenshots").apply { mkdirs() }
}
