package com.milan.b01.ui.home

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Paths

/**
 * 首页新卡片的真实像素截图：只负责把 360dp 下的层级、留白和文字折行留证。
 * 断言放在 [HomeCardsTextTest] 与既有布局测试里，这里不做脆弱的像素比对。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class HomeCardsScreenshotTest {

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
        locked = false,
        chargeState = 1,
        chargeRemainMinutes = 42.0,
        speedKmh = 0.0,
        tyrePressures = listOf(250.0, 252.0, 248.0, 251.0),
        latitude = null,
        longitude = null,
        signals = mapOf(
            "acSwitch" to "1",
            "acSetting" to "24",
            "acAirVolume" to "3",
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
            "sentryMode" to "1",
            "batteryVoltage" to "402",
            "batteryCurrent" to "18",
            "minBatteryTemp" to "28",
        ),
    )

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }

    private fun renderAndSave(
        fileName: String,
        width: Dp = 360.dp,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        compose.setContent {
            MilanTheme {
                Box(
                    Modifier
                        .requiredWidth(width)
                        .width(width)
                        .background(MilanBackground),
                ) {
                    Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            content()
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), fileName)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] $fileName ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Test
    fun `状态卡与空调卡截图`() {
        renderAndSave("home-redesign-hero-360dp.png") {
            StatusHero(status)
            ClimateCard(status = status, running = null, onControl = {})
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h1000dp-mdpi")
    fun `车身与充电卡片截图`() {
        val openDoor = status.copy(
            signals = status.signals + ("lbcmDriverDoorStatus" to "1"),
        )
        renderAndSave("home-redesign-body-charge-360dp.png") {
            BodySection(status = openDoor, running = null, onControl = {})
            ChargeCard(status = status, running = null, wide = false, onControl = {})
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h1000dp-mdpi")
    fun `四窗逐位读数截图`() {
        // 左前开 30%、右前全关、左后正在关、右后没信号：四种状态一屏看全。
        val mixedWindows = status.copy(
            signals = status.signals + mapOf(
                "driverWindowStatus" to "1",
                "leftFrontWindowPercent" to "30%",
                "leftRearWindowStatus" to "closing",
                "rightRearWindowStatus" to "",
            ),
        )
        renderAndSave("home-windows-360dp.png") {
            BodySection(status = mixedWindows, running = null, onControl = {})
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h1000dp-mdpi")
    fun `行驶数据与四轮胎压截图`() {
        renderAndSave("home-redesign-health-360dp.png") {
            VehicleFacts(status, sinceChargeKm = 128.0)
        }
    }

    @Test
    @Config(qualifiers = "w700dp-h1200dp-mdpi")
    fun `宽屏卡片双列截图`() {
        val openDoor = status.copy(
            signals = status.signals + ("lbcmDriverDoorStatus" to "1"),
        )
        renderAndSave("home-redesign-wide-700dp.png", width = 700.dp) {
            BodySection(status = openDoor, running = null, wide = true, onControl = {})
            ChargeCard(status = status, running = null, wide = true, onControl = {})
            VehicleFacts(status, wide = true, sinceChargeKm = 128.0)
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-mdpi")
    fun `特斯拉式首屏截图`() {
        renderAndSave("home-tesla-folded-360dp.png") {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                StatusHero(status)
                Spacer(Modifier.height(10.dp))
                QuickControls(
                    status = status,
                    running = null,
                    onControl = {},
                )
                Spacer(Modifier.height(12.dp))
                HomeSections(
                    status = status,
                    running = null,
                    wide = false,
                    onControl = {},
                    sinceChargeKm = 128.0,
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w700dp-h1200dp-mdpi")
    fun `特斯拉式宽屏首屏截图`() {
        renderAndSave("home-tesla-wide-700dp.png", width = 700.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                StatusHero(status)
                Spacer(Modifier.height(10.dp))
                QuickControls(
                    status = status,
                    running = null,
                    onControl = {},
                )
                Spacer(Modifier.height(12.dp))
                HomeSections(
                    status = status,
                    running = null,
                    wide = true,
                    onControl = {},
                    sinceChargeKm = 128.0,
                )
            }
        }
    }

    @Test
    fun `特斯拉式折叠行截图`() {
        renderAndSave("home-sections-360dp.png") {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                HomeSectionRow(
                    icon = MilanIconKind.Snowflake,
                    title = "空调",
                    subtitle = acSummary(status),
                    expanded = true,
                    onToggle = {},
                ) {
                    ClimateCard(status = status, running = null, onControl = {})
                }
                HomeSectionRow(
                    icon = MilanIconKind.Car,
                    title = "车门与车窗",
                    subtitle = bodySummary(status),
                    expanded = false,
                    onToggle = {},
                ) {}
                HomeSectionRow(
                    icon = MilanIconKind.Bolt,
                    title = "充电",
                    subtitle = chargeSummary(status),
                    expanded = false,
                    onToggle = {},
                ) {}
                HomeSectionRow(
                    icon = MilanIconKind.Chart,
                    title = "车辆状态",
                    subtitle = "已驻车 · 12,000 km · 4/4 已上报",
                    expanded = false,
                    onToggle = {},
                ) {}
                HomeSectionRow(
                    icon = MilanIconKind.Location,
                    title = "位置",
                    subtitle = "查看地图与导航",
                    expanded = false,
                    onToggle = {},
                ) {}
            }
        }
    }
}
