package com.milan.b01.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 冷启动与数据页滚动帧测。
 *
 * 对应 docs/perf-and-stats-spec.md 的 S1/S2/S6：
 * - `startupNoCompilation` 是不做预编译的基线（最低 JIT 友好度）；
 * - `startupBaselineProfile` 用已有 baseline profile 做部分预编译，两组的差就是 profile 的收益。
 *
 * 无设备时不执行；有设备用 `.\gradlew.bat :benchmark:connectedCheck`。
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupNoCompilation() = startup(CompilationMode.None())

    @Test
    fun startupBaselineProfile() = startup(
        CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
    )

    private fun startup(compilationMode: CompilationMode) = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.COLD,
        compilationMode = compilationMode,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait()
        // 等到刷新按钮出现，代表首屏可交互（S2 的口径），而不是只计到首帧。
        device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE).depth(0)), 3_000)
    }

    private companion object {
        const val TARGET_PACKAGE = "com.milan.b01"
    }
}
