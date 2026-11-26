package com.milan.b01.ui.components

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class OpPasswordDialogTest {

    @get:Rule
    val compose = createComposeRule()

    private var confirmed: String? = null

    private fun setContent() {
        confirmed = null
        compose.setContent {
            MilanTheme {
                OpPasswordDialog(
                    title = "设置操作密码",
                    hint = "用于控车前校验",
                    hasPassword = false,
                    onDismiss = {},
                    onConfirm = { confirmed = it },
                )
            }
        }
    }

    @Test
    fun `四位数字可以确认`() {
        setContent()
        compose.onNode(hasSetTextAction()).performTextInput("1234")
        compose.onNodeWithText("确定").assertIsEnabled().performClick()
        assertEquals("1234", confirmed)
    }

    @Test
    fun `不足四位不能确认`() {
        setContent()
        compose.onNode(hasSetTextAction()).performTextInput("12")
        compose.onNodeWithText("确定").assertIsNotEnabled()
    }

    @Test
    fun `非数字输入被拒绝`() {
        setContent()
        compose.onNode(hasSetTextAction()).performTextInput("12a3")
        compose.onNodeWithText("确定").assertIsNotEnabled()
    }

    @Test
    fun `超过六位会被截断或拒绝`() {
        setContent()
        compose.onNode(hasSetTextAction()).performTextInput("1234567")
        compose.onNodeWithText("确定").assertIsEnabled()
    }
}
