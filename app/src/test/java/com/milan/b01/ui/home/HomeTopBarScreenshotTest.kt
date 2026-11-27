package com.milan.b01.ui.home

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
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
 * 顶栏来源标签的像素证据：VIN、云端/缓存、新鲜度挤在第二行时是否仍然克制。
 *
 * 这是 Robolectric 真实绘制，不是模拟器截图；只留 360dp 手机宽度一档，
 * 因为宽屏顶栏有更多横向空间，问题只可能出现在窄屏。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class HomeTopBarScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }

    private fun render(source: HomeStatusSource, fileName: String) {
        compose.setContent {
            MilanTheme {
                Box(
                    Modifier
                        .requiredWidth(320.dp)
                        .background(MilanBackground)
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    TopBar(
                        title = "我的 B01",
                        vin = "LPAB1234567890626",
                        updatedAtMs = System.currentTimeMillis(),
                        source = source,
                        pollSeconds = 30,
                        refreshing = false,
                        onRefresh = {},
                    )
                }
            }
        }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), fileName)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] $fileName ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Test
    fun `云端来源顶栏截图`() = render(HomeStatusSource.CLOUD, "home-topbar-cloud-360dp.png")

    @Test
    fun `缓存来源顶栏截图`() = render(HomeStatusSource.CACHE, "home-topbar-cache-360dp.png")
}
