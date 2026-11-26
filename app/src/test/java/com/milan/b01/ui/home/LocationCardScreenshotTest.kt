package com.milan.b01.ui.home

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
 * 位置卡的像素级留证：真实静态图会被压暗，这里用一张同尺寸的"假地图"验证
 * 布局、圆角、压暗程度和导航按钮，不依赖测试期间访问高德。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi", application = Application::class)
class LocationCardScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }

    @Test
    fun `360dp 位置卡截图`() {
        val map = sampleMapBitmap()
        compose.setContent {
            MilanTheme {
                Box(
                    Modifier
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    LocationCardContent(
                        latitude = 25.831,
                        longitude = 114.935,
                        map = LocationMapState.Ready(map.asImageBitmap()),
                        address = LocationAddressState.Ready(
                            "江西省赣州市章贡区章江街道长征大道赣州市人民政府",
                        ),
                        onNavigate = {},
                        onRetryMap = {},
                    )
                }
            }
        }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), "location-card-360dp.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] ${file.name} ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    /**
     * 用一张真实高德静态图做底，才能判断"降饱和 + 42% 黑罩"后地名、道路是否还读得出来。
     * 资源缺失时退回程序化假图，保证截图测试本身不依赖网络与文件存在。
     */
    private fun sampleMapBitmap(): Bitmap {
        val stream = javaClass.classLoader?.getResourceAsStream("amap-sample.png")
        if (stream != null) return stream.use { BitmapFactory.decodeStream(it) }
        return fakeMapBitmap()
    }

    private fun fakeMapBitmap(): Bitmap {
        val width = 960
        val height = 480
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        canvas.drawColor(AndroidColor.rgb(242, 240, 233))

        // 水块
        paint.color = AndroidColor.rgb(214, 230, 239)
        canvas.drawRect(640f, 0f, 960f, 480f, paint)
        // 主路
        paint.color = AndroidColor.rgb(247, 231, 180)
        canvas.drawRect(430f, 0f, 468f, 480f, paint)
        // 横路
        paint.color = AndroidColor.rgb(255, 255, 255)
        canvas.drawRect(0f, 320f, 960f, 342f, paint)
        // 街区
        paint.color = AndroidColor.rgb(228, 224, 214)
        canvas.drawRect(80f, 60f, 300f, 230f, paint)
        canvas.drawRect(520f, 80f, 600f, 280f, paint)
        // 绿地
        paint.color = AndroidColor.rgb(221, 232, 213)
        canvas.drawRect(40f, 340f, 260f, 450f, paint)
        // 车辆标注（高德静态图中央那颗白钉的近似）
        paint.style = Paint.Style.FILL
        paint.color = AndroidColor.rgb(35, 35, 38)
        canvas.drawCircle(480f, 240f, 13f, paint)
        paint.color = AndroidColor.WHITE
        canvas.drawCircle(480f, 240f, 9f, paint)

        return bitmap
    }
}
