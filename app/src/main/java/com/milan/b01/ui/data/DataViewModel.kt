package com.milan.b01.ui.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.tracing.trace
import com.milan.b01.data.ControlEventSummary
import com.milan.b01.data.DataStats
import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.MileageComparison
import com.milan.b01.data.MileageConsistency
import com.milan.b01.data.ServerChargeSession
import com.milan.b01.data.SinceCharge
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.summarizeControlEvents
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.EnergyReportResult
import com.milan.b01.domain.LOCAL_RECORD_DAYS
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
 * 数据页的全部用户意图。
 *
 * 界面只描述"发生了什么"，"该取什么数、要不要打断在途请求、派生统计怎么重算"由 ViewModel 一处决定。
 */
sealed interface DataIntent {

    /** 进入页面 / 回到前台：24 小时内已有数据就直接看缓存；在途请求也不算。 */
    data object Refresh : DataIntent

    /** 下拉刷新、刷新按钮、错误重试：打断在途请求，清空错误，立刻重取。 */
    data object ForceRefresh : DataIntent

    /** 展开/收起服务端原始字段。 */
    data object ToggleRawFields : DataIntent

    /** 用户主动关掉错误提示（不触发重取）。 */
    data object DismissError : DataIntent
}

/**
 * 数据页唯一的状态源（不可变）。
 *
 * 服务端统计全部集中在 [report]；界面不再自己聚合"本地能耗趋势"或"电量曲线"——
 * 这些曲线既和服务端口径对不上，又会在接口缺字段时画出另一组数字。
 * 本地采样只保留充电会话与"自上次充电"；逐段行程已从数据页删除，刷新时不再重建 Trip，
 * 也不在 UI 状态里保留没有出口的行程字段。
 * 窗口统计只保留会话条数；电量、电费、电耗需要服务端计量字段，不在本地推算。
 */
data class DataUiState(
    val report: EnergyReport? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    /** 本地记录的固定统计窗口（天，固定 30 天）；车端统计各自按自然日/自然周取数，不受它影响。 */
    val windowDays: Int = LOCAL_RECORD_DAYS,
    val rawFieldsVisible: Boolean = false,
    /** 零跑服务端充电历史（新到旧）；本地会话只通过 [stats] 读取，服务端记录没有 SOC。 */
    val serverSessions: List<ServerChargeSession> = emptyList(),
    /** 服务端充电历史单独失败的原因；为空表示本轮没有失败（可能是服务端确认无记录）。 */
    val serverSessionsError: String? = null,
    /** 自上次充电以来的里程与 SOC 变化（只含采样事实，不含推算电量）。 */
    val sinceCharge: SinceCharge? = null,
    /** 统计窗口内的远程温控/哨兵操作；说明这些电是在哪些车控操作期间用掉的。 */
    val controlSummary: ControlEventSummary = ControlEventSummary(),
    /**
     * 首页车况总里程与服务端累计里程的交叉校验。
     *
     * 两个数字都会展示；这里只决定"能不能下结论"，不替用户选一个值。
     */
    val mileage: MileageComparison = MileageComparison(),
    val vin: String = "",
    /** 这屏数字的来源（服务端全量 / 服务端部分字段 / 仅本地 / 无数据）。 */
    val sourceQuality: EnergyDataQuality = EnergyDataQuality.EMPTY,
    /**
     * 当前展示的 [report] 是否是“上一次成功获取”的旧报表。
     *
     * 远程失败时保留旧报表是为了不让页面变空，但必须标成旧数据；
     * 不能沿用本次的 LOCAL_ONLY 标签，否则用户会以为这组服务端数字是本地记录。
     */
    val reportStale: Boolean = false,
    /** [error] 是否来自本地记录读取失败；否则按远端失败展示，避免用户去查网络。 */
    val errorFromLocal: Boolean = false,
    /** 派生统计：本地窗口会话的唯一出口，随数据与窗口在映射层一次算好。 */
    val stats: DataStats = DataStats(),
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
) {
    /**
     * 服务端充电总量：只求一次，供“充电记录”卡使用。
     *
     * `copy()` 生成的新 state 会按自己的 [serverSessions] 重新惰性求值，不会带着旧总量。
     */
    internal val serverChargeEnergyKwh: Double by lazy {
        sumServerChargeEnergy(serverSessions)
    }
}

/**
 * UseCase 结果 → 界面状态（纯函数，可脱离 Android 测试）。
 *
 * 三条规则是有意为之：
 * 1. 本地快照缺失时**保留上一轮**的本地数据（远端接口出问题时，历史统计不该跟着消失）；
 * 2. 远端报表缺失时保留上一轮的报表，并在 `error` 里说明原因；
 * 3. 错误文案的优先级是"本地失败 > 远端失败"——本地记录是页面的一部分，先说清它为什么缺。
 *
 * 窗口统计直接复用 `HistoryAggregator` 已切好的会话，不再在映射层过滤第二遍；
 * 后续无关的状态变化（展开原始字段、加载态）直接复用同一份 `stats`。
 */
internal fun EnergyReportResult.toUiState(
    previous: DataUiState,
    vehicleOdometerKm: Double? = null,
    vehicleOdometerAtMs: Long? = null,
): DataUiState {
    if (noVehicleSelected) {
        return DataUiState(
            isLoading = false,
            error = "尚未选择车辆",
            windowDays = rangeDays,
            nowMs = nowMs,
            loadToken = previous.loadToken,
        )
    }
    val local = snapshot
    // 换车/换号后，上一台车的报表与本地记录不能继续挂在新 VIN 上。
    val sameVehicle = previous.vin.isBlank() || previous.vin == vin
    val carry = if (sameVehicle) previous else DataUiState(windowDays = rangeDays, loadToken = previous.loadToken)
    val nextSessions = local?.sessions ?: carry.stats.rangeSessions
    // 服务端充电历史独立于本地快照：本轮拿到（哪怕是空列表）就覆盖，失败才保留上一轮。
    val nextServerSessions = serverChargeSessions ?: carry.serverSessions
    val nextReport = report ?: carry.report
    val nextMileage = MileageConsistency.compare(
        vehicleKm = vehicleOdometerKm,
        vehicleAtMs = vehicleOdometerAtMs,
        serverKm = nextReport?.totalMileageKm,
        serverAtMs = nextReport?.capturedAtMs,
    )
    val nextSince = if (local != null) local.sinceCharge else carry.sinceCharge
    val nextControlSummary = local?.controlEvents?.let(::summarizeControlEvents)
        ?: carry.controlSummary
    val staleReport = report == null && carry.report != null
    return carry.copy(
        isLoading = false,
        vin = vin,
        windowDays = rangeDays,
        nowMs = nowMs,
        report = nextReport,
        reportStale = staleReport,
        serverSessions = nextServerSessions,
        serverSessionsError = chargeHistoryError,
        sinceCharge = nextSince,
        controlSummary = nextControlSummary,
        mileage = nextMileage,
        sourceQuality = quality,
        errorFromLocal = localError != null,
        // HistoryAggregator 已经按同一个 30 天窗口切好；stats 是本地会话的唯一出口，
        // 不再在映射层二次过滤，也不再保留第二份 sessions 列表。
        stats = DataStats(rangeSessions = nextSessions),
        error = localError ?: remoteError,
    )
}

/** 取一份能耗报表；抽成接口只为让 ViewModel 能在 JVM 测试里换掉真实 UseCase。 */
internal fun interface EnergyReportLoader {
    suspend fun load(): EnergyReportResult
}

/**
 * 数据页（MVI）：一个 StateFlow + 一个 onIntent 入口。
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
                // 必须允许下一次进入页面自动重试，而不是等 24 小时。
                if (_state.value.report != null &&
                    _state.value.error == null &&
                    _state.value.serverSessionsError == null &&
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

            DataIntent.ToggleRawFields -> _state.update { it.copy(rawFieldsVisible = !it.rawFieldsVisible) }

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
            // 取数完成时读一次镜像：数据页展示的“App 车况”必须与首页同一来源，
            // 不能在这里另取一份遥测，否则又会出现第三个口径。
            val vehicle = StatusMirror.peek(getApplication<Application>())
                ?.takeIf { result.vin.isBlank() || it.vin == result.vin }
            val remoteSucceeded = result.report != null && result.remoteError == null
            _state.update { current ->
                result.toUiState(
                    previous = current,
                    vehicleOdometerKm = vehicle?.odometerKm,
                    vehicleOdometerAtMs = vehicle?.updatedAtMs,
                ).copy(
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
        /** 自动刷新的数据保鲜期：24 小时内进页面直接看缓存，一天只在首次进入时取一次数。 */
        const val AUTO_REFRESH_TTL_MS = 24L * 60 * 60 * 1000
    }
}
