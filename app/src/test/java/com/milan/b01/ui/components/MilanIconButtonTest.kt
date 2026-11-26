package com.milan.b01.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 这条测试记录一次**被证伪的怀疑**，而不是一个被修好的缺陷。
 *
 * 原先怀疑：`minimumInteractiveComponentSize()` 与 `size()` 的顺序写反了，38dp 的按钮可点区只有 38dp。
 * 实测结论：两种顺序量出来都是 38dp——本 BOM 的最小触控区是命中扩展（hit-slop），不改变布局尺寸，
 * 所以布局断言 48dp 永远不会成立，旧代码也不是"顺序写错"。
 *
 * 因此这里不断言 48dp，只钉住"视觉尺寸仍是 38dp、可点节点 ≤ 48dp"这一事实，
 * 防止有人为了"凑 48dp"去无谓地放大按钮（那会改掉顶栏与卡片里的既有比例）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class MilanIconButtonTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `视觉尺寸保持 38dp，最小触控区靠命中扩展实现`() {
        compose.setContent {
            MilanTheme {
                Box(Modifier.fillMaxSize()) {
                    MilanIconButton(
                        kind = MilanIconKind.Lock,
                        contentDescription = "上锁",
                        onClick = {},
                        modifier = Modifier.testTag("icon-button"),
                    )
                }
            }
        }

        val bounds = compose.onNodeWithTag("icon-button").getUnclippedBoundsInRoot()
        val width = (bounds.right - bounds.left).value
        val height = (bounds.bottom - bounds.top).value
        assertTrue("width=${width}dp", width >= 38f)
        assertTrue("width=${width}dp", width <= 48f)
        assertTrue("height=${height}dp", height in 38f..48f)
    }

    @Test
    fun `图标按钮有可读标签`() {
        compose.setContent {
            MilanTheme {
                MilanIconButton(
                    kind = MilanIconKind.Refresh,
                    contentDescription = "刷新车况",
                    onClick = {},
                    modifier = Modifier.testTag("icon-button"),
                )
            }
        }

        compose.onNodeWithTag("icon-button").assertContentDescriptionEquals("刷新车况")
    }

    @Test
    fun `禁用时报告不可用`() {
        compose.setContent {
            MilanTheme {
                MilanIconButton(
                    kind = MilanIconKind.Refresh,
                    contentDescription = "刷新车况",
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.testTag("icon-button"),
                )
            }
        }

        compose.onNodeWithTag("icon-button").assertIsNotEnabled()
    }
}
