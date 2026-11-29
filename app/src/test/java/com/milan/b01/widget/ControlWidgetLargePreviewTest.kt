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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.R
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSurface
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
 * 4×4 控车面板的版式预览：只在 250dp 方形里检查"六个键 + 信息头"会不会挤。
 *
 * 和在桌面上真正跑的 [ControlWidgetLarge] 是同一组尺寸/字号/颜色，但这里是 Compose 画的，
 * 只用于设计留证；Glance 的 RemoteViews 表现仍要真机验收。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class ControlWidgetLargePreviewTest {

    @get:Rule
    val compose = createComposeRule()

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `4x4 六个动作版式预览`() {
        render("control-widget-4x4.png", locked = false, acOn = false, windowOpen = false, charging = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun `4x4 已上锁空调开充电中版式预览`() {
        render("control-widget-4x4-active.png", locked = true, acOn = true, windowOpen = true, charging = true)
    }

    private fun render(
        fileName: String,
        locked: Boolean,
        acOn: Boolean,
        windowOpen: Boolean,
        charging: Boolean,
    ) {
        compose.setContent {
            MilanTheme {
                Box(
                    Modifier
                        .requiredSize(250.dp, 250.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MilanBackground),
                ) {
                    PreviewLarge(locked, acOn, windowOpen, charging)
                }
            }
        }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), fileName)
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] $fileName ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Composable
    private fun PreviewLarge(
        locked: Boolean,
        acOn: Boolean,
        windowOpen: Boolean,
        charging: Boolean,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "502",
                        color = MilanPrimary,
                        fontSize = 32.sp,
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
                    Text("车况 18:05", color = MilanTertiary, fontSize = 9.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(if (locked) MilanSuccess else MilanSecondary, RoundedCornerShape(3.dp)),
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
                            append("后备箱已关")
                            append(if (acOn) " · 空调开" else " · 空调关")
                        },
                        color = MilanTertiary,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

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

            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewTile(
                    Modifier.weight(1f),
                    if (locked) R.drawable.ic_tesla_lock else R.drawable.ic_tesla_unlock,
                    if (locked) "已上锁" else "未上锁",
                    active = !locked,
                )
                PreviewTile(
                    Modifier.weight(1f),
                    R.drawable.ic_tesla_climate,
                    if (acOn) "空调开" else "空调关",
                    active = acOn,
                )
                PreviewTile(
                    Modifier.weight(1f),
                    R.drawable.ic_tesla_window,
                    if (windowOpen) "车窗开" else "车窗关",
                    active = windowOpen,
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewTile(Modifier.weight(1f), R.drawable.ic_action_trunk, "后备箱关", active = false)
                PreviewTile(
                    Modifier.weight(1f),
                    R.drawable.ic_tesla_bolt,
                    if (charging) "充电中" else "未充电",
                    active = charging,
                )
                PreviewTile(Modifier.weight(1f), R.drawable.ic_tesla_horn, "寻车", active = false)
            }
        }
    }

    @Composable
    private fun PreviewTile(modifier: Modifier, iconRes: Int, label: String, active: Boolean) {
        Column(
            modifier = modifier
                .height(64.dp)
                .clip(RoundedCornerShape(MilanRadius.tile))
                .background(MilanSurface),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = label,
                modifier = Modifier.size(26.dp),
                colorFilter = ColorFilter.tint(if (active) MilanSuccess else MilanSecondary),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                color = if (active) MilanSuccess else MilanSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}
