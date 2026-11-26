package com.milan.b01.app

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.Color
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
 * 主框架宽/窄两档版式：宽屏走左侧 NavigationRail，窄屏保留底部 TabBar。
 * 用假内容渲染，避免把 Home/Data/Profile 的真实网络与 ViewModel 拉进版式测试。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class MilanShellScaffoldTest {

    @get:Rule
    val compose = createComposeRule()

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }

    private fun render(wide: Boolean, fileName: String) {
        compose.setContent {
            MilanTheme {
                MilanShellScaffold(
                    wide = wide,
                    currentTab = Tab.Home,
                    onSelect = {},
                    content = { Text("页面内容", color = Color.White) },
                )
            }
        }
        compose.onNodeWithText("车辆").assertIsDisplayed()
        compose.onNodeWithText("数据").assertIsDisplayed()
        compose.onNodeWithText("我的").assertIsDisplayed()
        compose.onNodeWithText("页面内容").assertIsDisplayed()
        if (wide) {
            compose.onNodeWithTag("milan-shell-rail").assertExists()
            compose.onNodeWithTag("milan-shell-tabbar").assertDoesNotExist()
        } else {
            compose.onNodeWithTag("milan-shell-tabbar").assertExists()
            compose.onNodeWithTag("milan-shell-rail").assertDoesNotExist()
        }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), fileName)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] $fileName ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Test
    fun `窄屏底部标签栏截图`() {
        render(wide = false, fileName = "milan-shell-360dp.png")
    }

    @Test
    @Config(qualifiers = "w700dp-h900dp-mdpi")
    fun `宽屏左侧导航栏截图`() {
        render(wide = true, fileName = "milan-shell-wide-700dp.png")
    }
}
