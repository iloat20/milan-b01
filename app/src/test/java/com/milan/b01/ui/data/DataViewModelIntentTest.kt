package com.milan.b01.ui.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.data.ChargeSession
import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.HistorySnapshot
import com.milan.b01.domain.EnergyReportResult
import com.milan.b01.domain.LOCAL_RECORD_DAYS
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 意图连续派发后的状态收敛，以及"中间态不泄漏"。
 *
 * 取消 7/30 切换后窗口固定为 [LOCAL_RECORD_DAYS]，这里锁两件事：
 * 1. 任何一次发射出来的状态里，`stats` 只能来自当前窗口，不能出现"统计按旧窗口算"的中间态；
 * 2. 在途的旧请求即使晚于新请求返回，也不能覆盖新结果（靠 `loadToken`，不是靠"取消恰好生效"）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DataViewModelIntentTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val collectScope = CoroutineScope(dispatcher)
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val now = 1_700_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        collectScope.cancel()
        Dispatchers.resetMain()
    }

    private fun recentSession() = ChargeSession(
        vin = VIN,
        startMs = now - 3 * DAY_MS,
        endMs = now - 3 * DAY_MS + 40 * 60_000L,
        startSoc = 30.0,
        endSoc = 50.0,
    )

    private fun olderSession() = ChargeSession(
        vin = VIN,
        startMs = now - 20 * DAY_MS,
        endMs = now - 20 * DAY_MS + 60 * 60_000L,
        startSoc = 20.0,
        endSoc = 55.0,
    )

    /** 模拟仓储的 30 天窗口：20 天前那次充电在窗口内。 */
    private fun snapshot() = HistorySnapshot(
        sessions = listOf(olderSession(), recentSession()),
        sinceCharge = null,
        mileageKm = 70.0,
    )

    private fun report(cumulative: Double = 300.0) = EnergyReport(
        averageConsumption = 12.0,
        cumulativeEnergyKwh = cumulative,
        totalMileageKm = 300.0,
        weeklyTrend = listOf(EnergyPoint("2026-11-09", 12.5, "2026-11-15")),
    )

    private fun result(cumulative: Double = 300.0) = EnergyReportResult(
        vin = VIN,
        report = report(cumulative),
        snapshot = snapshot(),
        rangeDays = LOCAL_RECORD_DAYS,
        nowMs = now,
        quality = EnergyDataQuality.REMOTE_FULL,
    )

    private fun newViewModel(loader: EnergyReportLoader): Pair<DataViewModel, MutableList<DataUiState>> {
        val viewModel = DataViewModel(app, loader)
        val seen = ArrayList<DataUiState>()
        collectScope.launch { viewModel.state.collect { seen += it } }
        return viewModel to seen
    }

    @Test
    fun `ForceRefresh 之后 ToggleRawFields，状态收敛且数字是固定 30 天窗口`() {
        val (viewModel, _) = newViewModel { result() }

        viewModel.onIntent(DataIntent.ForceRefresh)
        viewModel.onIntent(DataIntent.ToggleRawFields)

        val final = viewModel.state.value
        assertEquals("窗口固定为 30 天", LOCAL_RECORD_DAYS, final.windowDays)
        assertEquals("原始字段开关", true, final.rawFieldsVisible)
        assertEquals("加载态已收敛", false, final.isLoading)
        assertNull("不该留下错误", final.error)
        assertEquals(EnergyDataQuality.REMOTE_FULL, final.sourceQuality)

        // 窗口统计只保留充电会话条数；电量/电费/行程都不再从本地推算。
        assertEquals(2, final.stats.rangeSessions.size)
        assertEquals(300.0, final.report?.cumulativeEnergyKwh ?: -1.0, 0.001)
    }

    @Test
    fun `任何一次发射的 state 里 stats 都与自己的数据和窗口自洽`() {
        val (viewModel, seen) = newViewModel { result() }

        viewModel.onIntent(DataIntent.ForceRefresh)
        viewModel.onIntent(DataIntent.ToggleRawFields)

        assertTrue("应当留有多帧状态", seen.size >= 3)
        seen.forEach { state ->
            // 加载帧允许没有会话；已加载帧必须是当前窗口的两段会话，不能出现半更新列表。
            assertTrue(
                "窗口 ${state.windowDays} 的会话数异常",
                state.stats.rangeSessions.isEmpty() || state.stats.rangeSessions.size == 2,
            )
        }

        // 原始字段一旦展开，不允许在后续帧里被翻回去。
        val firstVisibleIndex = seen.indexOfFirst { it.rawFieldsVisible }
        assertTrue(firstVisibleIndex >= 0)
        seen.drop(firstVisibleIndex).forEach { assertTrue(it.rawFieldsVisible) }
    }

    @Test
    fun `在途的旧请求晚于新请求返回时，不得覆盖新结果`() {
        val firstCallGate = CompletableDeferred<Unit>()
        var loadCount = 0
        val loader = EnergyReportLoader {
            loadCount += 1
            if (loadCount == 1) {
                // 故意吞掉取消异常，模拟"取消是协作式的、收尾代码仍会跑完"的那种协程。
                try {
                    firstCallGate.await()
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // 忽略取消，继续返回旧结果
                }
                result(cumulative = 999.0)
            } else {
                result()
            }
        }
        val (viewModel, _) = newViewModel(loader)
        // 构造后保持静默，首次点开/进入数据页才取数。
        assertEquals(false, viewModel.state.value.isLoading)
        viewModel.onIntent(DataIntent.Refresh)
        assertTrue("首次加载应在途", viewModel.state.value.isLoading)

        // 第一次请求还挂在 gate 上时强制刷新：新请求会取消旧协程，但旧协程会"跑完"并返回旧结果。
        viewModel.onIntent(DataIntent.ForceRefresh)
        firstCallGate.complete(Unit)

        val final = viewModel.state.value
        assertEquals(LOCAL_RECORD_DAYS, final.windowDays)
        assertEquals(2, final.stats.rangeSessions.size)
        assertEquals("旧请求的报表不得覆盖新结果", 300.0, final.report?.cumulativeEnergyKwh ?: -1.0, 0.001)
    }

    @Test
    fun `Refresh 在加载中不会打断，DismissError 只清错误`() {
        val gate = CompletableDeferred<Unit>()
        var loads = 0
        val loader = EnergyReportLoader {
            loads += 1
            if (loads == 1) {
                try {
                    gate.await()
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // 同上：忽略取消
                }
            }
            result()
        }
        val (viewModel, _) = newViewModel(loader)
        // 构造不自动取数，先模拟用户第一次点开「用车数据」。
        viewModel.onIntent(DataIntent.Refresh)
        // 首次加载还没回来：此时的 Refresh 应当被忽略（不打断用户刚发起的请求）。
        assertTrue("首次加载应在途", viewModel.state.value.isLoading)
        viewModel.onIntent(DataIntent.Refresh)
        assertEquals("Refresh 不该再发一次请求", 1, loads)

        gate.complete(Unit)
        assertEquals(false, viewModel.state.value.isLoading)

        // 制造一个错误，再清掉：DismissError 只动 error，不触发取数。
        val failed = DataViewModel(app, EnergyReportLoader { throw IllegalStateException("网络超时") })
        failed.onIntent(DataIntent.ForceRefresh)
        assertEquals("网络超时", failed.state.value.error)
        val before = loads
        failed.onIntent(DataIntent.DismissError)
        assertNull(failed.state.value.error)
        assertEquals("DismissError 不该触发取数", before, loads)
    }

    @Test
    fun `构造后不自动取数，第一次明确刷新才打接口`() {
        var loads = 0
        val (viewModel, _) = newViewModel {
            loads += 1
            result()
        }
        assertEquals("DataViewModel 构造后应保持静默", 0, loads)
        assertEquals(false, viewModel.state.value.isLoading)

        viewModel.onIntent(DataIntent.ForceRefresh)
        assertEquals(1, loads)
    }

    @Test
    fun `数据新鲜时 Refresh 不再打接口，ForceRefresh 仍然取数`() {
        var loads = 0
        val (viewModel, _) = newViewModel {
            loads += 1
            result()
        }
        // 首次由用户点开触发，取完才算“数据新鲜”。
        viewModel.onIntent(DataIntent.ForceRefresh)
        assertEquals(1, loads)
        assertEquals(false, viewModel.state.value.isLoading)

        viewModel.onIntent(DataIntent.Refresh)
        assertEquals("24 小时内的自动刷新应直接看缓存", 1, loads)
        // 不重新取数时也要把“现在”推到本次恢复的时刻，否则相对时间和日标签会停在旧时间。
        assertTrue(viewModel.state.value.nowMs > now)

        viewModel.onIntent(DataIntent.ForceRefresh)
        assertEquals("下拉/按钮刷新不受节流影响", 2, loads)
    }

    private companion object {
        const val VIN = "LPAB1234567890626"
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
