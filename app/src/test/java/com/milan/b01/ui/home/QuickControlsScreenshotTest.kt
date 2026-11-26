package com.milan.b01.ui.home

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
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
 * 用 Robolectric 的原生图形渲染出真实像素，落成 PNG，供 360dp / 700dp 两档人工对比。
 *
 * 这不是模拟器截图，是 Compose 在 Robolectric NATIVE 图形下的真实绘制结果；
 * 目的是在同一次构建里把"列数/间距"以图片形式留证，不依赖是否有真机在线。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class QuickControlsScreenshotTest {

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
        speedKmh = null,
        tyrePressures = emptyList(),
        latitude = null,
        longitude = null,
        signals = mapOf(
            "acSwitch" to "0",
            "bbcmBackDoorStatus" to "0",
        ),
    )

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }

    private fun renderAndSave(
        status: VehicleStatus = this.status,
        widthDp: Int,
        fileName: String,
    ) {
        compose.setContent {
            MilanTheme {
                Box(
                    Modifier
                        .requiredWidth(widthDp.dp)
                        .width(widthDp.dp)
                        .background(MilanBackground)
                        .padding(vertical = 12.dp),
                ) {
                    QuickControls(status = status, running = null, onControl = {})
                }
            }
        }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), fileName)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] $fileName ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Test
    fun `360dp 一行四项截图`() {
        renderAndSave(widthDp = 320, fileName = "quick-controls-360dp.png")
    }

    @Test
    fun `后备箱开启态截图`() {
        val open = status.copy(
            signals = status.signals + ("bbcmBackDoorStatus" to "1"),
        )
        renderAndSave(status = open, widthDp = 320, fileName = "quick-controls-trunk-open-360dp.png")
    }

    @Test
    @Config(qualifiers = "w700dp-h900dp-mdpi")
    fun `700dp 一行四项截图`() {
        renderAndSave(widthDp = 644, fileName = "quick-controls-700dp.png")
    }
}
