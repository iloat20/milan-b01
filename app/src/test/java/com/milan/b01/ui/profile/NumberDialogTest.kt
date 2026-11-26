package com.milan.b01.ui.profile

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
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
class NumberDialogTest {

    @get:Rule
    val compose = createComposeRule()

    private var confirmed: Double? = null

    private fun setContent(current: Double = 62.0) {
        confirmed = null
        compose.setContent {
            MilanTheme {
                NumberDialog(
                    title = "电池容量",
                    suffix = "kWh",
                    current = current,
                    onDismiss = {},
                    onConfirm = { confirmed = it },
                )
            }
        }
    }

    @Test
    fun `初始值可以直接保存`() {
        setContent()
        compose.onNodeWithText("保存").assertIsEnabled().performClick()
        assertEquals(62.0, confirmed ?: 0.0, 0.001)
    }

    @Test
    fun `零值不能保存`() {
        setContent()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("0")
        compose.onNodeWithText("保存").assertIsNotEnabled()
    }

    @Test
    fun `非数字不能保存`() {
        setContent()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("abc")
        compose.onNodeWithText("保存").assertIsNotEnabled()
    }
}
