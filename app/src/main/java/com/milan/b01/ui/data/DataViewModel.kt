package com.milan.b01.ui.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.tracing.trace
import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyReport
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.EnergyReportResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

/**
 * 首页数据卡的全部用户意图。
 *
 * 界面只描述"发生了什么"，"该取什么数、要不要打断在途请求、派生统计怎么重算"由 ViewModel 一处决定。
 */
sealed interface DataIntent {

    /** 进入页面 / 回到前台：24 小时内已有数据就直接看缓存；在途请求也不算。 */
    data object Refresh : DataIntent

    /** 下拉刷新、刷新按钮、错误重试：打断在途请求，清空错误，立刻重取。 */
    data object ForceRefresh : DataIntent

    /** 用户主动关掉错误提示（不触发重取）。 */
    data object DismissError : DataIntent
}

/**
 * 首页数据卡唯一的状态源（不可变）。
 *
 * 服务端统计全部集中在 [report]；全屏数据页删除后，这里只保留首页真正读取的字段：
 * 综合能耗 / 两段里程、加载态与错误。
 * 趋势、充电记录、原始字段、统计窗口与里程交叉校验已随数据页删除。
 */
data class DataUiState(
    val report: EnergyReport? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val vin: String = "",
    /** 这屏数字的来源（服务端全量 / 服务端部分字段 / 仅本地 / 无数据）；只用于自动刷新判据。 */
    val sourceQuality: EnergyDataQuality = EnergyDataQuality.EMPTY,
    /**
     * 当前展示的 [report] 是否是“上一次成功获取”的旧报表。
     *
     * 远程失败时保留旧报表是为了不让页面变空，但必须标成旧数据；
     * 不能沿用本次的 LOCAL_ONLY 标签，否则用户会以为这组服务端数字是本地记录。
     */
    val reportStale: Boolean = false,
    /**
     * 生成这份状态的时间基准。
     *
     * 之前窗口统计在 getter 里调 `System.currentTimeMillis()`：同一个 state
     * 两次读取可能得到不同结果，Compose 的快照比较不稳定，也没法写测试。把"现在"固化进 state。
     */
    val nowMs: Long = System.currentTimeMillis(),
    /**
     * 上一次**成功**取数完成的时间（墙钟）。
     *
     * 用来判断"进页面要不要自动刷新"：数据还新鲜就不发请求。别用 [nowMs] 判，
     * 它是被测用例钉死的时间基准，和生产时钟不是一回事。
     */
    val loadedAtMs: Long = 0L,
    /**
     * 控制面字段（界面不读）：每次请求取数就 +1，用来给"在途的旧请求"发一张过期票。
     *
     * 没有它就得再开一个 `var refreshJob` 存 Job 才能判断"这次回来的是不是当前这次"，
     * 而取消是协作式的：旧协程被取消后，已经跨过挂起点的收尾代码仍可能写一次 state。
     * 所以票放在唯一的状态源里，写入前比对一次即可，不需要第二个可变字段。
     */
    val loadToken: Long = 0,
)

/**
 * UseCase 结果 → 界面状态（纯函数，可脱离 Android 测试）。
 *
 * 两条规则是有意为之：
 * 1. 远端报表缺失时保留上一轮的报表，并在 `error` 里说明原因；
 * 2. 错误文案的优先级是"本地失败 > 远端失败"——本地记录读取失败也要说清楚。
 */
internal fun EnergyReportResult.toUiState(previous: DataUiState): DataUiState {
    if (noVehicleSelected) {
        return DataUiState(
            isLoading = false,
            error = "尚未选择车辆",
            nowMs = nowMs,
            loadToken = previous.loadToken,
        )
    }
    // 换车/换号后，上一台车的报表与本地记录不能继续挂在新 VIN 上。
    val sameVehicle = previous.vin.isBlank() || previous.vin == vin
    val carry = if (sameVehicle) previous else DataUiState(loadToken = previous.loadToken)
    val nextReport = report ?: carry.report
    val staleReport = report == null && carry.report != null
    return carry.copy(
        isLoading = false,
        vin = vin,
        nowMs = nowMs,
        report = nextReport,
        reportStale = staleReport,
        sourceQuality = quality,
        error = localError ?: remoteError,
    )
}

/** 取一份能耗报表；抽成接口只为让 ViewModel 能在 JVM 测试里换掉真实 UseCase。 */
internal fun interface EnergyReportLoader {
    suspend fun load(): EnergyReportResult
}

/**
 * 数据卡（MVI）：一个 StateFlow + 一个 onIntent 入口。
 *
 * [state] 是这里唯一的可变状态：没有第二个 `MutableStateFlow` 存"展开状态"，
 * 也没有 `var refreshJob`（在途请求的判定改用 [DataUiState.loadToken] + `collectLatest`，
 * 后者负责真正的取消）。取数仍走 [AppUseCases.refreshEnergyReport]，这里只做意图分派、
 * 状态归并与派生统计。
 */
class DataViewModel internal constructor(
    application: Application,
    private val loadEnergyReport: EnergyReportLoader,
) : AndroidViewModel(application) {

    /** 生产路径：单参数构造器，`ViewModelProvider` 按 (Application) 反射创建。 */
    constructor(application: Application) : this(
        application = application,
        loadEnergyReport = EnergyReportLoader {
            AppUseCases.of(application).refreshEnergyReport.execute()
        },
    )

    private val _state = MutableStateFlow(DataUiState())
    val state: StateFlow<DataUiState> = _state.asStateFlow()

    /**
     * 真正的取数请求队列。
     *
     * 不能直接监听 [DataUiState.loadToken]：StateFlow 一创建就会发射初始 0，
     * 让 DataViewModel 在构造时自动打一轮接口；换车/登出时为了作废旧结果也会推高
     * token，但那次并不想取数。用独立 Channel 只接“用户/页面明确要求刷新”的票，
     * 构造后保持静默，直到第一次点开「用车数据」或进入数据页。
     */
    private val loadRequests = Channel<Long>(Channel.BUFFERED)

    private val useCases = AppUseCases.of(application)
    private val session = useCases.session
    private var signedOut = false
    /** 当前会话选中的 VIN；用于识别“车已切换但旧报表还新鲜”的情况。 */
    private var selectedVin = ""
    private var selectedEpoch = -1L

    init {
        // 与首页相同：Activity 级 ViewModel 在退出登录后不会销毁。会话归零时立刻丢掉
        // 上一位用户的能耗报表/本地记录，避免下一次登录第一帧显示旧账号数据。
        viewModelScope.launch {
            var hadSession = false
            try {
                session.session.collect { stored ->
                    if (stored != null) {
                        hadSession = true
                        signedOut = false
                        val newVin = stored.selectedVin
                        val newEpoch = stored.sessionEpoch
                        if (newVin != selectedVin || newEpoch != selectedEpoch) {
                            val firstObservation = selectedEpoch < 0
                            val epochChanged = newEpoch != selectedEpoch
                            selectedVin = newVin
                            selectedEpoch = newEpoch
                            // 换车/换会话后旧报表不再属于当前页面，不能在新车/新账号上继续显示。
                            // 只清空状态、不自动取数：能耗报表只在用户点开「用车数据」时刷新。
                            // 首次观察会话时不清：用户可能在 Session 流首次发射前就点开了卡片，
                            // 这一轮结果本来就属于当前 VIN，不能因为会话刚落定就被丢掉。
                            if (!firstObservation && (epochChanged || _state.value.vin != newVin)) {
                                _state.value = DataUiState(
                                    loadToken = _state.value.loadToken + 1,
                                )
                            }
                        }
                    } else if (hadSession) {
                        hadSession = false
                        signedOut = true
                        selectedVin = ""
                        resetAfterSignOut()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                signedOut = true
                selectedVin = ""
                resetAfterSignOut()
            }
        }
        // 每次 requestLoad 投一张票；collectLatest 在新票到来时取消上一张票的协程，
        // 所以"强制刷新打断在途请求"不需要额外持有 Job。
        viewModelScope.launch {
            loadRequests.receiveAsFlow().collectLatest { token -> load(token) }
        }
    }

    private fun resetAfterSignOut() {
        // +1 让在途请求的票失效；signout 状态下这次 load 会立即返回，不会真的打接口。
        _state.value = DataUiState(isLoading = false, loadToken = _state.value.loadToken + 1)
    }

    fun onIntent(intent: DataIntent) {
        // 会话已经归零时，页面残留的点击不能把 signedOut 翻回 false，更不能触发取数。
        if (signedOut) return
        when (intent) {
            DataIntent.Refresh -> {
                // 自动刷新（进入页面/回到前台）不该打断用户刚发起的请求，也不该重置错误提示。
                if (_state.value.isLoading) return
                // 数据还新鲜就别再打一轮接口：进数据页/切标签回来不再每次都刷新。
                // 下拉刷新与"刷新"按钮走 ForceRefresh，不受这个节流影响。
                val fresh = System.currentTimeMillis() - _state.value.loadedAtMs
                // 上一次失败（error 非空）时不走新鲜度短路：可能是远端刚失败、本地快照也缺失，
                // 必须允许下一次进入页面自动重试，而不是等保鲜期过去。
                if (_state.value.report != null &&
                    _state.value.error == null &&
                    _state.value.sourceQuality.isRemote &&
                    (selectedVin.isBlank() || _state.value.vin == selectedVin) &&
                    fresh in 0..AUTO_REFRESH_TTL_MS
                ) {
                    // 数据没重新取，但“现在”变了：恢复/手动刷新时至少让相对时间和日标签回到当下。
                    val now = System.currentTimeMillis()
                    _state.update { it.copy(nowMs = now) }
                    return
                }
                // 已经有数据时后台静默取数：不置加载态，页面上的旧数字原样留着，
                // 回来的结果只改真正变了的字段，不整页闪一下。
                requestLoad(showLoading = _state.value.report == null)
            }

            DataIntent.ForceRefresh -> requestLoad(showLoading = true)

            DataIntent.DismissError -> _state.update { it.copy(error = null) }
        }
    }

    /** 唯一的"开始一轮取数"入口：清错误、按需置加载中、换票，再把票投进取数队列。 */
    private fun requestLoad(showLoading: Boolean) {
        // 原子地拿新票：换车/登出可能同时在推高 loadToken，先读后写会把票写回去。
        val token = _state.updateAndGet {
            it.copy(isLoading = showLoading, error = null, loadToken = it.loadToken + 1)
        }.loadToken
        loadRequests.trySend(token)
    }

    private suspend fun load(token: Long) {
        if (signedOut) return
        // 取数可能在用户切车之后才返回：记下发请求时的 VIN，结果属于另一台车时直接丢弃，
        // 不能把 A 车的报表写进已选中 B 车的数据页。
        val expectedVin = selectedVin
        val result = try {
            // 分段计时（readSession / localSnapshot / remoteEnergy）在 UseCase 里，
            // 这里再包一层总耗时，Perfetto 里能看出"四段加起来占多少"。
            trace("refreshEnergyReport") { loadEnergyReport.load() }
        } catch (e: CancellationException) {
            // 切页/退出/刷新打断导致的取消不是失败；只有"最新那次"被取消才复位加载态。
            if (isCurrent(token)) _state.update { it.copy(isLoading = false) }
            throw e
        } catch (e: Exception) {
            if (isCurrent(token)) {
                _state.update { it.copy(isLoading = false, error = e.message ?: "能耗数据加载失败") }
            }
            return
        }
        // 请求期间用户已退出登录：结果属于上一位用户，不能写进新一帧。
        if (signedOut) return
        if (expectedVin.isNotBlank() && result.vin.isNotBlank() && result.vin != expectedVin) return
        if (isCurrent(token)) {
            val remoteSucceeded = result.report != null && result.remoteError == null
            _state.update { current ->
                result.toUiState(previous = current).copy(
                    // 只有成功取到远程报表才推进“已加载”时间；失败时保留旧值，
                    // 否则下一次进入页面会以为数据还新鲜，24 小时内不再重试。
                    // 换车后失败不能沿用上一台车的 loadedAtMs，否则新车的首次加载会被跳过。
                    loadedAtMs = if (remoteSucceeded) {
                        System.currentTimeMillis()
                    } else if (current.vin == result.vin) {
                        current.loadedAtMs
                    } else {
                        0L
                    },
                )
            }
        }
    }

    /** 这张票是不是"当前这张"：不是就直接丢弃，别用过期的结果盖掉新结果。 */
    private fun isCurrent(token: Long): Boolean = _state.value.loadToken == token

    private companion object {
        /**
         * 自动刷新的数据保鲜期：15 分钟内反复展开数据卡直接看缓存。
         *
         * 不再是 24 小时：全屏数据页删除后，只剩首页一个用户主动点开的折叠卡，
         * 一天只取一次会让“今天跑了多少”经常停在昨天；15 分钟既挡住连续点开，
         * 又保证每次真正想看时是新的。手动刷新/下拉仍走 ForceRefresh，不受此限。
         */
        const val AUTO_REFRESH_TTL_MS = 15L * 60 * 1000
    }
}
