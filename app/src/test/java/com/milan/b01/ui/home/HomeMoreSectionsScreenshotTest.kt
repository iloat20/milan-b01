package com.milan.b01.ui.home

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.milan.b01.data.EnergyBreakdown
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.EnergySlice
import com.milan.b01.data.EnergySliceKind
import com.milan.b01.ui.data.DataUiState
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Paths

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h900dp-mdpi", application = Application::class)
class HomeMoreSectionsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `首页数据卡只保留综合能耗近7天与车辆累计`() {
        val nowMs = 1_796_011_200_000L
        val report = EnergyReport(
            averageConsumption = 13.2,
            cumulativeEnergyKwh = 1_240.0,
            totalMileageKm = 9_800.0,
            deliveryDays = 128,
            recentMileageKm = 46.0,
            todayMileageKm = 12.0,
            todayEnergyKwh = 1.7,
            mileageTrend = listOf(
                EnergyPoint("2026-11-24", 6.0),
                EnergyPoint("2026-11-25", 8.0),
                EnergyPoint("2026-11-26", 5.0),
                EnergyPoint("2026-11-27", 9.0),
                EnergyPoint("2026-11-28", 7.0),
                EnergyPoint("2026-11-29", 6.0),
                EnergyPoint("2026-11-30", 5.0),
            ),
            weeklyTrend = listOf(
                EnergyPoint("2026-10-19", 13.8),
                EnergyPoint("2026-10-26", 13.1),
                EnergyPoint("2026-11-02", 14.2),
                EnergyPoint("2026-11-09", 12.9),
                EnergyPoint("2026-11-16", 13.4),
                EnergyPoint("2026-11-23", 13.2),
            ),
            composition = listOf(
                EnergySlice("驱动", 52.6, EnergySliceKind.DRIVE),
                EnergySlice("空调", 8.1, EnergySliceKind.AC),
                EnergySlice("停车/哨兵", 2.4, EnergySliceKind.OTHER),
            ),
            breakdown = EnergyBreakdown(52.6, 8.1, 2.4),
            rankLabel = "31%",
            capturedAtMs = nowMs - 600_000L,
        )
        val state = DataUiState(
            report = report,
            loadedAtMs = nowMs - 600_000L,
            nowMs = nowMs,
        )

        compose.setContent {
            MilanTheme {
                Surface(modifier = Modifier.requiredWidth(360.dp), color = MilanBackground) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        HomeDataCards(state = state, onRefresh = {})
                    }
                }
            }
        }

        compose.onNodeWithText("综合能耗 · 车端").assertExists()
        compose.onNodeWithText("近 7 天里程").assertExists()
        compose.onNodeWithText("车辆累计").assertExists()
        compose.onNodeWithText("刷新").assertDoesNotExist()
        compose.onNodeWithText("能耗趋势").assertDoesNotExist()
        compose.onNodeWithText("累计用电").assertDoesNotExist()
        compose.onNodeWithText("原始字段").assertDoesNotExist()

        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), "home-data-cards-360dp.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] home-data-cards-360dp.png ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Test
    fun `每次点开用车数据触发一次自动刷新，收起不触发`() {
        var opens = 0
        var forces = 0
        val report = EnergyReport(
            averageConsumption = 13.2,
            todayMileageKm = 12.0,
            capturedAtMs = 1_763_000_000_000L,
        )
        compose.setContent {
            MilanTheme {
                HomeMoreSections(
                    dataState = DataUiState(report = report, nowMs = 1_763_000_000_000L),
                    onOpenData = { opens += 1 },
                    onRefreshData = { forces += 1 },
                )
            }
        }

        compose.onNodeWithText("用车数据").performClick()
        compose.waitForIdle()
        assertEquals("展开走自动刷新", 1, opens)
        assertEquals("展开不强制取数", 0, forces)

        compose.onNodeWithText("用车数据").performClick()
        compose.waitForIdle()
        assertEquals("收起不刷新", 1, opens)

        compose.onNodeWithText("用车数据").performClick()
        compose.waitForIdle()
        assertEquals("再次展开再刷新一次", 2, opens)
        assertEquals("整个过程都不该强制", 0, forces)
    }

    @Test
    fun `首页折叠行摘要显示数据与我的`() {
        compose.setContent {
            MilanTheme {
                Surface(modifier = Modifier.requiredWidth(360.dp), color = MilanBackground) {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        Column {
                            HomeSectionRow(
                                icon = com.milan.b01.ui.icons.MilanIconKind.Data,
                                title = "用车数据",
                                subtitle = "13.2 kWh/100km · 近 7 天里程 46 km · 累计 9,800 km",
                                expanded = false,
                                onToggle = {},
                            ) { Text("展开内容") }
                            HomeSectionRow(
                                icon = com.milan.b01.ui.icons.MilanIconKind.Person,
                                title = "我的",
                                subtitle = "零跑 B01 · 138****0000 · v0.4.47",
                                expanded = false,
                                onToggle = {},
                            ) { Text("展开内容") }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("用车数据").assertExists()
        compose.onNodeWithText("我的").assertExists()

        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), "home-more-rows-360dp.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] home-more-rows-360dp.png ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    @Test
    fun `首页我的卡复用设置内容`() {
        compose.setContent {
            MilanTheme {
                Surface(modifier = Modifier.requiredWidth(360.dp), color = MilanBackground) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        com.milan.b01.ui.profile.ProfileContent()
                    }
                }
            }
        }
        compose.onNodeWithText("零跑 B01").assertExists()
        compose.onNodeWithText("操作密码").assertExists()
        compose.onNodeWithText("退出登录").assertExists()

        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(outputDir(), "home-profile-content-360dp.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("[screenshot] home-profile-content-360dp.png ${bitmap.width}x${bitmap.height} -> ${file.absolutePath}")
    }

    private fun outputDir(): File {
        val cwd = Paths.get(System.getProperty("user.dir") ?: ".").toAbsolutePath()
        val root = if (cwd.fileName?.toString() == "app") cwd.parent else cwd
        return File(root.toFile(), "build/reports/screenshots").apply { mkdirs() }
    }
}
