package com.milan.b01.ui.data

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.milan.b01.data.ChargeSession
import com.milan.b01.data.DataStats
import com.milan.b01.data.ServerChargeKind
import com.milan.b01.data.ServerChargeSession
import com.milan.b01.data.SinceCharge
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Paths

/**
 * 数据页服务端/本地数据段的 360dp 预览。
 *
 * 不在单测里连真实账号，所以这里用固定样例锁版式：
 * 充电段不能出现 SOC 区间；本地段不能出现估算电费、行驶耗电或 kWh。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h900dp-mdpi", application = Application::class)
class ServerDataScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `server charge section shows energy and kind without fake soc`() {
        val state = DataUiState(
            serverSessions = listOf(
                serverSession(1_760_000_000_000L, 31.2, ServerChargeKind.DC),
                serverSession(1_759_000_000_000L, 7.5, ServerChargeKind.AC),
            ),
            windowDays = 30,
            nowMs = 1_760_500_000_000L,
        )

        compose.setContent { Preview { ChargingSection(state) } }
        compose.onNodeWithText("充电记录").assertExists()
        compose.onNodeWithText("近 30 天充入", substring = true).assertExists()
        compose.onNodeWithText("服务端不含起止 SOC 与电费；电量为充电枪输出。")
            .assertExists()
        // 没有起止 SOC，就不能出现本地那种 “30% → 40%” 的假区间。
        assertTrue(
            runCatching { compose.onNodeWithText("0% → 0%").assertExists() }.isFailure,
        )
        capture("server-charge-360dp.png")
    }

    @Test
    fun `charging habit card summarizes sessions without estimating`() {
        val state = DataUiState(
            serverSessions = listOf(
                serverSession(1_760_000_000_000L, 31.2, ServerChargeKind.DC),
                serverSession(1_759_900_000_000L, 28.0, ServerChargeKind.AC),
                serverSession(1_759_800_000_000L, 7.5, ServerChargeKind.AC),
                serverSession(1_759_700_000_000L, 19.0, ServerChargeKind.UNKNOWN),
            ),
            windowDays = 30,
            nowMs = 1_760_500_000_000L,
        )

        compose.setContent { Preview { ChargingHabitCard(state) } }
        compose.onNodeWithText("充电习惯").assertExists()
        compose.onNodeWithText("平均单次").assertExists()
        compose.onNodeWithText("平均间隔").assertExists()
        compose.onNodeWithText("慢充").assertExists()
        compose.onNodeWithText("快充").assertExists()
        compose.onNodeWithText("充电开始时段").assertExists()
        compose.onNodeWithText("按充电记录起止时间", substring = true).assertExists()
        capture("data-charging-habits-360dp.png")
    }

    @Test
    fun `merged charging section stacks since habits and records`() {
        val state = DataUiState(
            sinceCharge = SinceCharge(
                chargedAtMs = 1_759_000_000_000L,
                distanceKm = 12.0,
                socFrom = 40.0,
                socTo = 30.0,
                chargingNow = false,
                sampledAtMs = 1_760_400_000_000L,
            ),
            serverSessions = listOf(
                serverSession(1_760_000_000_000L, 31.2, ServerChargeKind.DC),
                serverSession(1_759_000_000_000L, 28.0, ServerChargeKind.AC),
            ),
            windowDays = 30,
            nowMs = 1_760_500_000_000L,
        )

        compose.setContent { Preview { ChargingSection(state) } }
        compose.onNodeWithText("自上次充电").assertExists()
        compose.onNodeWithText("上次充完跑了").assertExists()
        compose.onNodeWithText("日均行驶").assertExists()
        compose.onNodeWithText("充电习惯").assertExists()
        compose.onNodeWithText("充电记录").assertExists()
        capture("data-charging-merged-360dp.png")
    }

    @Test
    fun `single session does not repeat itself as a habit card`() {
        val state = DataUiState(
            serverSessions = listOf(
                serverSession(1_760_000_000_000L, 31.2, ServerChargeKind.DC),
            ),
            windowDays = 30,
            nowMs = 1_760_500_000_000L,
        )

        compose.setContent { Preview { ChargingSection(state) } }
        compose.onNodeWithText("充电记录").assertExists()
        // 单次记录没有“习惯”：平均单次/结构/时段都会退化成同一行数据，不能重复成两张卡。
        assertTrue(
            runCatching { compose.onNodeWithText("充电习惯").assertExists() }.isFailure,
        )
        capture("data-charging-single-360dp.png")
    }

    @Test
    fun `local charge section keeps only raw samples without estimated energy`() {
        val session = ChargeSession(
            vin = "LPAB1234567890626",
            startMs = 1_759_000_000_000L,
            endMs = 1_759_000_000_000L + 80 * 60_000L,
            startSoc = 30.0,
            endSoc = 55.0,
        )
        val state = DataUiState(
            stats = DataStats(rangeSessions = listOf(session)),
            windowDays = 30,
            nowMs = 1_760_500_000_000L,
        )

        compose.setContent { Preview { ChargingSection(state) } }
        compose.onNodeWithText("本地充电采样").assertExists()
        compose.onNodeWithText("电量 30% → 55%").assertExists()
        // 估算电费、行驶耗电、每段 kWh / kWh/100km 都不应再出现。
        listOf("估算电费", "行驶耗电", "kWh", "kWh/100km").forEach { forbidden ->
            assertTrue(
                runCatching { compose.onNodeWithText(forbidden, substring = true).assertExists() }.isFailure,
            )
        }
        capture("local-samples-360dp.png")
    }

    @Composable
    private fun Preview(content: @Composable () -> Unit) {
        MilanTheme {
            Column(
                Modifier
                    .width(360.dp)
                    .background(MilanBackground)
                    .padding(20.dp),
            ) {
                content()
            }
        }
    }

    private fun serverSession(startMs: Long, energy: Double, kind: ServerChargeKind) =
        ServerChargeSession(
            vin = "LPAB1234567890626",
            startMs = startMs,
            endMs = startMs + 80 * 60_000L,
            energyKwh = energy,
            kind = kind,
        )

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }
}
