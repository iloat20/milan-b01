package com.milan.b01.widget

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.R
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanTertiary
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
 * 小组件版式预览：不是 Glance RemoteViews 的真机截图，而是在 Robolectric NATIVE 图形下
 * 按同一组尺寸/字号/颜色画一遍，用来检查 4×2 在 250dp 宽时会不会挤。
 *
 * 0.3.43 的预览刻意不放车辆图：镜头只留给“续航/更新时间 + 锁止/车窗/空调 + 四个动作”。
 * 真正上桌面的仍是 [ControlWidget]；这张图只做设计留证，不能当作真机验收。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class ControlWidgetPreviewTest {

    @get:Rule
    val compose = createComposeRule()

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `4x2 理想式未上锁版式预览`() {
        renderWidget("control-widget-344.png", trunkOpen = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `4x2 后备箱打开版式预览`() {
        renderWidget("control-widget-344-trunk-open.png", trunkOpen = true)
    }

    /** 控车后的点亮态：已上锁 + 空调开，锁与雪花两枚图标都是绿。 */
    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `4x2 已上锁且空调开版式预览`() {
        renderWidget("control-widget-344-active.png", trunkOpen = false, locked = true, acOn = true)
    }

    private fun renderWidget(
        fileName: String,
        trunkOpen: Boolean,
        locked: Boolean = false,
        acOn: Boolean = false,
    ) {
        compose.setContent {
            MilanTheme {
                Box(
                    Modifier
                        .requiredSize(250.dp, 148.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MilanBackground),
                ) {
                    PreviewWidget(trunkOpen, locked, acOn)
                }
            }
        }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), fileName)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] $fileName ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Composable
    private fun PreviewWidget(trunkOpen: Boolean, locked: Boolean, acOn: Boolean) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "502",
                        color = MilanPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        "km",
                        color = MilanTertiary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text("控车 18:05", color = MilanTertiary, fontSize = 9.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(
                                    if (locked) MilanSuccess else MilanSecondary,
                                    RoundedCornerShape(3.dp),
                                ),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (locked) "已上锁" else "未上锁",
                            color = if (locked) MilanSuccess else MilanSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        buildString {
                            append(if (trunkOpen) "后备箱未关" else "后备箱已关")
                            append(if (acOn) " · 空调开" else " · 空调关")
                        },
                        color = MilanTertiary,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(MilanBorder, RoundedCornerShape(2.dp)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(0.62f)
                        .height(3.dp)
                        .background(MilanSuccess, RoundedCornerShape(2.dp)),
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 格子画车况：已上锁 = 闭合锁，未上锁 = 开口锁；两个方向都点亮成绿。
                PreviewAction(
                    if (locked) R.drawable.ic_tesla_lock else R.drawable.ic_tesla_unlock,
                    if (locked) "已上锁" else "未上锁",
                    active = true,
                )
                PreviewAction(
                    R.drawable.ic_tesla_climate,
                    if (acOn) "空调开" else "空调关",
                    active = acOn,
                )
                // 后备箱开/合共用一张线稿（与首页 actionSurfaceImageRes 同一份），开着时点亮。
                PreviewAction(
                    R.drawable.ic_action_trunk,
                    if (trunkOpen) "后备箱开" else "后备箱关",
                    active = trunkOpen,
                )
                PreviewAction(R.drawable.ic_tesla_horn, "寻车", active = false)
            }
        }
    }

    @Composable
    private fun PreviewAction(iconRes: Int, label: String, active: Boolean, iconSize: Dp = 24.dp) {
        Column(
            modifier = Modifier
                .width(50.dp)
                .height(52.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = label,
                modifier = Modifier.size(iconSize),
                colorFilter = ColorFilter.tint(if (active) MilanSuccess else MilanSecondary),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                color = if (active) MilanSuccess else MilanSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}
