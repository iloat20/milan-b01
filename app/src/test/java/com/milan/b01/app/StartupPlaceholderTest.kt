package com.milan.b01.app

import android.app.Application
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import android.graphics.Color as AndroidColor

/**
 * 启动/退出那一帧"闪一下"的两个来源，各钉一条：
 *
 * 1. 窗口背景色（XML 的 `milan_background`）与 Compose 内容底色（`MilanBackground`）必须是同一个值，
 *    否则启动窗口撤掉、Compose 首帧上屏时会跳一次色。
 * 2. 会话就绪前根布局不能是空的，否则用户看到的是"黑屏没内容"。
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class StartupPlaceholderTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `窗口背景色与 Compose 内容底色一致`() {
        val windowBackground =
            RuntimeEnvironment.getApplication().getColor(com.milan.b01.R.color.milan_background)
        assertEquals("窗口背景必须是纯黑", AndroidColor.BLACK, windowBackground)
        assertEquals(
            "MilanBackground 与窗口背景必须是同一个值，否则会跳色",
            windowBackground,
            MilanBackground.toArgb(),
        )
    }

    @Test
    fun `会话未就绪时显示占位而不是空白`() {
        compose.setContent { MilanTheme { StartupPlaceholder() } }

        compose.onNodeWithText("MILAN").assertExists()
        compose.onNodeWithText("正在载入车辆…").assertExists()
    }
}
