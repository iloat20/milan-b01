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
import com.milan.b01.data.EnergyBreakdown
import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.ServerTrip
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
import java.time.LocalDate
import java.time.ZoneId

/**
 * 周趋势结论的 360dp 预览：柱图之外必须能直接读到最新周、上一周、均值和环比。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h900dp-mdpi", application = Application::class)
class DataInsightScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val nowMs = LocalDate.of(2026, 11, 25)
        .atStartOfDay(ZoneId.of("Asia/Shanghai"))
        .toInstant()
        .toEpochMilli()

    @Test
    fun `weekly chart ends with a readable comparison`() {
        val report = EnergyReport(
            weeklyTrend = listOf(
                EnergyPoint("2026-11-02", 12.8),
                EnergyPoint("2026-11-09", 12.2),
                EnergyPoint("2026-11-16", 12.1),
                EnergyPoint("2026-11-23", 11.4),
            ),
        )

        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    WeeklyTrendSection(report, nowMs)
                }
            }
        }

        compose.onNodeWithText("能耗趋势").assertExists()
        compose.onNodeWithText("近 4 周均值", substring = true).assertExists()
        compose.onNodeWithText("较上周", substring = true).assertExists()
        capture("data-weekly-insight-360dp.png")
    }

    @Test
    fun `hero surfaces the latest week direction above the fold`() {
        val report = EnergyReport(
            averageConsumption = 12.1,
            recentMileageKm = 126.0,
            totalMileageKm = 6_105.0,
            mileageTrend = listOf(
                EnergyPoint("2026-11-19", 12.0),
                EnergyPoint("2026-11-25", 7.0),
            ),
            cumulativeEnergyKwh = 1_240.0,
            weeklyTrend = listOf(
                EnergyPoint("2026-11-16", 12.1),
                EnergyPoint("2026-11-23", 11.4),
            ),
        )

        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    EnergyHero(report, nowMs)
                }
            }
        }

        compose.onNodeWithText("本周 11.4", substring = true).assertExists()
        compose.onNodeWithText("较上周", substring = true).assertExists()
        compose.onNodeWithText("6,105 km").assertExists()
        capture("data-hero-360dp.png")
    }

    @Test
    fun `mileage card adds average best and active days`() {
        val report = EnergyReport(
            recentMileageKm = 70.0,
            mileageTrend = listOf(
                EnergyPoint("2026-11-19", 0.0),
                EnergyPoint("2026-11-20", 12.0),
                EnergyPoint("2026-11-21", 18.0),
                EnergyPoint("2026-11-22", 0.0),
                EnergyPoint("2026-11-23", 24.0),
                EnergyPoint("2026-11-24", 7.0),
                EnergyPoint("2026-11-25", 9.0),
            ),
        )

        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    MileageSection(report, nowMs)
                }
            }
        }

        compose.onNodeWithText("日均").assertExists()
        compose.onNodeWithText("有行驶").assertExists()
        compose.onNodeWithText("5/7 天").assertExists()
        capture("data-mileage-insight-360dp.png")
    }

    @Test
    fun `trip summary card shows only cloud proven speed metrics`() {
        val trips = listOf(
            ServerTrip(
                vin = "LPAB1234567890626",
                startMs = nowMs - 3 * 60 * 60_000L,
                endMs = nowMs - 2 * 60 * 60_000L,
                distanceKm = 24.0,
                maxSpeedKmh = 72.0,
            ),
            ServerTrip(
                vin = "LPAB1234567890626",
                startMs = nowMs - 90 * 60_000L,
                endMs = nowMs - 60 * 60_000L,
                distanceKm = 6.0,
                maxSpeedKmh = 45.0,
            ),
        )

        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    TripSummaryCard(trips, expanded = false, onToggle = {})
                }
            }
        }

        compose.onNodeWithText("行程摘要").assertExists()
        compose.onNodeWithText("平均车速（含停车）").assertExists()
        compose.onNodeWithText("最高车速").assertExists()
        compose.onNodeWithText("含停车等待", substring = true).assertExists()
        compose.onNodeWithText("30 分钟", substring = true).assertExists()
        capture("data-driving-360dp.png")
    }

    @Test
    fun `trip summary card keeps a placeholder when cloud has no trips`() {
        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    TripSummaryCard(emptyList(), expanded = false, onToggle = {})
                }
            }
        }

        // 没有行程时卡片也必须存在并说明原因，不能整块消失。
        compose.onNodeWithText("行程摘要").assertExists()
        compose.onNodeWithText("云端暂未返回逐段行程", substring = true).assertExists()
        compose.onNodeWithText("查看全部", substring = true).assertDoesNotExist()
        capture("data-trip-empty-360dp.png")
    }

    @Test
    fun `breakdown names kwh totals as 用电 instead of 电耗`() {
        val breakdown = EnergyBreakdown(
            driveKwh = 52.6,
            acKwh = 8.1,
            otherKwh = 3.3,
        )
        val report = EnergyReport(
            composition = breakdown.toSlices(),
            breakdown = breakdown,
        )

        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    EnergyBreakdownCard(report)
                }
            }
        }

        compose.onNodeWithText("上周用电构成").assertExists()
        compose.onNodeWithText("驱动用电").assertExists()
        compose.onNodeWithText("整车用电（含附件）").assertExists()
        compose.onNodeWithText("空调 + 其他占整车", substring = true).assertExists()
        // kWh 是“用了多少电”，不是百公里电耗；旧标签会把 52.6 kWh 读成 52.6 kWh/100km。
        listOf("驱动电耗", "整车电耗").forEach { forbidden ->
            assertTrue(
                runCatching { compose.onNodeWithText(forbidden).assertExists() }.isFailure,
            )
        }
        capture("data-breakdown-360dp.png")
    }

    @Test
    fun `vehicle totals adds daily average and calls kwh 用电`() {
        val report = EnergyReport(
            totalMileageKm = 6_105.0,
            cumulativeEnergyKwh = 1_240.0,
            deliveryDays = 210,
            rankLabel = "31%",
        )

        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    VehicleTotalsCard(
                        report,
                        DataUiState(
                            report = report,
                            sourceQuality = EnergyDataQuality.REMOTE_FULL,
                            nowMs = nowMs,
                        ),
                    )
                }
            }
        }

        compose.onNodeWithText("车辆累计").assertExists()
        compose.onNodeWithText("累计用电").assertExists()
        compose.onNodeWithText("提车以来日均").assertExists()
        compose.onNodeWithText("29.1 km/天").assertExists()
        capture("data-vehicle-totals-360dp.png")
    }

    @Test
    fun `stale report is labeled before the content`() {
        val staleAt = nowMs - 2 * 60 * 60_000L
        val state = DataUiState(
            report = EnergyReport(capturedAtMs = staleAt),
            reportStale = true,
            loadedAtMs = staleAt,
            nowMs = nowMs,
        )

        compose.setContent {
            MilanTheme {
                Column(
                    Modifier
                        .width(360.dp)
                        .background(MilanBackground)
                        .padding(20.dp),
                ) {
                    DataFreshnessLine(state)
                }
            }
        }

        compose.onNodeWithText("上次成功更新", substring = true).assertExists()
        capture("data-freshness-360dp.png")
    }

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
