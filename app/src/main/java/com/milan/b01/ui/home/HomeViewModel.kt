package com.milan.b01.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.data.AppSettings
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.ControlOutcome
import com.milan.b01.domain.SurfacePushThrottle
import com.milan.b01.domain.VehicleStatusResult
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HomeViewModel(
    private val useCases: AppUseCases,
    private val mirror: HomeMirror,
) : ViewModel() {

    /**
     * 车况刷新用 60 秒推送节流：30 秒一轮轮询里，车况没实质变化就不重建小组件。
     * 节流对象由本页持有（而不是住进 UseCase），窗口才能和后台 Worker 互不干扰。
     */
    private val statusRefresh = useCases.createStatusRefresh(SurfacePushThrottle(WIDGET_PUSH_INTERVAL_MS))

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var pollJob: Job? = null

    /**
     * 首页 ViewModel 跟着 Activity 存活：退出登录后它不会被销毁，下一次登录还会复用同一个实例。
     * 因此必须监听会话归零，把上一位用户的车辆、状态、控车标记清掉，否则新账号会先看到旧车。
     */
    private var signedOut = false

    /**
     * 会话代次：每次“有会话 → 无会话”跳变时 +1。
     *
     * 仅靠 [signedOut] 挡不住“登出后立刻又登录”的窗口：旧账号的请求在重新登录后返回时，
     * `signedOut` 已经恢复 false，旧结果就会写进新账号的首页。请求/控车启动时记下代次，
     * 回来后比对；代次不一致说明它属于上一段会话。
     */
    private var sessionEpoch = 0L

    /** 首页刷新代次：轮询/下拉/切车都会发起请求，只有最后发起的那次结果能写 UI。 */
    private var loadToken = 0L

    /** 并发车况请求的单飞闸门：轮询/下拉/控车补拉不会同时各开一条 HTTP。 */
    private val loadGate = HomeLoadGate()

    /** 连续车况失败次数：轮询按它指数退避，成功后归零。 */
    private var consecutiveFailures = 0

    // 首帧本地预载；退出登录会 cancel，再登录必须能重新创建，否则 start() 只会 join 一个已取消的 Job。
    private var seedJob: Job? = null

    init {
        viewModelScope.launch {
            var hadSession = false
            try {
                useCases.session.session.collect { stored ->
                    if (stored != null) {
                        hadSession = true
                        signedOut = false
                    } else if (hadSession) {
                        hadSession = false
                        signedOut = true
                        resetAfterSignOut()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // DataStore 读失败时根导航会降级到登录页，这里同样不能继续展示旧账号数据。
                signedOut = true
                resetAfterSignOut()
            }
        }
        // 轮询间隔由 settings 流更新；循环里不再每轮读 DataStore。
        viewModelScope.launch {
            try {
                useCases.settings.settings.collect { current ->
                    if (!signedOut) {
                        val seconds = current.pollSeconds.coerceIn(5, 600)
                        if (_state.value.pollSeconds != seconds) {
                            _state.update { it.copy(pollSeconds = seconds) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 设置读取失败时沿用当前间隔。
            }
        }
    }
    private fun resetAfterSignOut() {
        sessionEpoch++
        loadToken++
        pollJob?.cancel()
        pollJob = null
        seedJob?.cancel()
        seedJob = null
        loadGate.clearQueue()
        consecutiveFailures = 0
        _state.value = HomeUiState()
    }

    /** 首页唯一入口，见 [HomeIntent]。并发判断仍在这里做，Intent 只表达"发生了什么"。 */
    fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.Start -> start()
            HomeIntent.Stop -> stop()
            HomeIntent.Refresh -> refresh()
            is HomeIntent.Control -> control(intent.command)
            is HomeIntent.SubmitOpPassword -> submitOpPassword(intent.password)
            HomeIntent.CancelOpPassword -> cancelOpPassword()
            HomeIntent.DismissControlMessage -> dismissControlMessage()
            HomeIntent.DismissVerification -> dismissVerification()
        }
    }

    private fun start() {
        if (pollJob?.isActive == true) return
        signedOut = false
        // 车辆状态行的“自充电后”里程只读本地历史，不触发能耗接口。
        viewModelScope.launch { loadSinceCharge() }
        val seed = seedJob ?: viewModelScope.launch { seedFromCache() }.also { seedJob = it }
        pollJob = viewModelScope.launch {
            seed.join()
            val seconds = pollIntervalSeconds()
            _state.update { it.copy(pollSeconds = seconds) }
            if (shouldLoadNow()) load()
            while (isActive) {
                delay(
                    HomePollPolicy.delayMs(
                        nowMs = System.currentTimeMillis(),
                        updatedAtMs = _state.value.updatedAtMs,
                        pollSeconds = _state.value.pollSeconds,
                        cloudStatus = _state.value.statusSource == HomeStatusSource.CLOUD &&
                            _state.value.status != null,
                        failures = consecutiveFailures,
                    ),
                )
                load()
            }
        }
    }

    /** 云端数据还在一个轮询周期内时，快速前后台切换不重复请求。 */
    private fun shouldLoadNow(): Boolean = HomePollPolicy.shouldLoadNow(
        nowMs = System.currentTimeMillis(),
        updatedAtMs = _state.value.updatedAtMs,
        pollSeconds = _state.value.pollSeconds,
        cloudStatus = _state.value.statusSource == HomeStatusSource.CLOUD &&
            _state.value.status != null,
        failures = consecutiveFailures,
    )

    private fun stop() {
        pollJob?.cancel()
        pollJob = null
        // 离页后不能再把排队的刷新补跑出去；在途请求自然结束，不在这里新开连接。
        loadGate.clearQueue()
        if (_state.value.refreshing) _state.update { it.copy(refreshing = false) } // 离页清掉假转圈
    }

    private fun refresh() {
        if (signedOut) return
        viewModelScope.launch { loadSinceCharge() }
        viewModelScope.launch { load(showRefreshIndicator = true) }
    }

    /**
     * 下发一条控车指令；成功后只更新控车相关字段，不整份拉车况。
     *
     * 服务端要求带 `oppwd`，本地没有操作密码时先把指令挂起，等界面弹窗收密码再发。
     * 去重、执行中标记、结果收尾都在 [com.milan.b01.domain.ExecuteControlCommandUseCase] 里，
     * 与小组件/磁贴用的是同一套规则。
     */
    private fun control(command: ControlCommand) {
        if (signedOut || _state.value.startingCommand != null) return
        if (_state.value.vehicle == null) return
        if (_state.value.runningCommand != null || _state.value.pendingCommand != null) return
        // 上一条还在等裁决：可能已经下发成功，再点一次就是下发两遍。
        _state.value.uncertainCommand?.let {
            _state.update { current -> current.copy(controlMessage = "$it 结果确认中，请稍候", controlFailed = false) }
            return
        }
        // 上一条已发出但车辆没确认：再点一次可能下发两遍，等它结案。
        _state.value.verification?.takeIf { it.phase == VerificationPhase.WAITING }?.let {
            _state.update { current -> current.copy(controlMessage = "${it.label} 待车辆确认，请稍候", controlFailed = false) }
            return
        }
        if (_state.value.verificationExtraCount > 0) {
            _state.update {
                it.copy(controlMessage = "还有待确认的控车指令，请先刷新车况", controlFailed = false)
            }
            return
        }
        // 读密码是挂起操作：同步占位挡住第二次点击，避免两条协程各弹一次密码框、后一条覆盖前一条。
        _state.update { it.copy(startingCommand = command.label) }
        val epoch = sessionEpoch
        viewModelScope.launch {
            try {
                val password = runCatching { useCases.executeControl.savedPassword() }.getOrNull()
                // 读密码期间可能已经登出/换号；旧会话的指令不能挂到新账号的首页上。
                if (signedOut || epoch != sessionEpoch) return@launch
                if (password.isNullOrBlank()) {
                    _state.update { current ->
                        if (current.runningCommand != null || current.pendingCommand != null) {
                            current
                        } else {
                            current.copy(pendingCommand = command, controlMessage = null, controlFailed = false)
                        }
                    }
                } else {
                    send(command, password, epoch)
                }
            } finally {
                // 只有仍属于同一段会话时才释放；resetAfterSignOut 已经复位过，旧协程不能把
                // 新会话刚刚占上的“启动中”抢回 null。
                if (epoch == sessionEpoch) _state.update { it.copy(startingCommand = null) }
            }
        }
    }

    /** 弹窗里确认操作密码：保存到本机后立即下发挂起的指令。 */
    private fun submitOpPassword(password: String) {
        if (signedOut) return
        val command = _state.value.pendingCommand ?: return
        val clean = password.trim()
        if (clean.isBlank()) return
        _state.update { it.copy(pendingCommand = null, startingCommand = command.label) }
        val epoch = sessionEpoch
        viewModelScope.launch {
            try {
                // 存不下（Keystore 不可用）也不阻塞这次下发，只是下次还要重新输入。
                ignoreFailure { useCases.executeControl.rememberPassword(clean) }
                if (epoch != sessionEpoch) return@launch
                send(command, clean, epoch)
            } finally {
                if (epoch == sessionEpoch) _state.update { it.copy(startingCommand = null) }
            }
        }
    }

    private fun cancelOpPassword() {
        _state.update { it.copy(pendingCommand = null) }
    }

    private suspend fun send(command: ControlCommand, password: String, epoch: Long) {
        if (epoch != sessionEpoch) return
        val target = _state.value.vehicle ?: return
        if (signedOut) return
        _state.update { it.copy(runningCommand = command.label, startingCommand = null, controlMessage = null, controlFailed = false) }
        var outcome: ControlOutcome? = null
        try {
            outcome = useCases.executeControl.executeInline(target, command, password)
        } finally {
            // 取消/异常兜底；正常返回按结果一次性更新，少一帧"按钮先恢复、状态再翻"。
            if (outcome == null && epoch == sessionEpoch) _state.update { it.copy(runningCommand = null) }
        }
        val done = checkNotNull(outcome)
        if (signedOut || epoch != sessionEpoch) return
        when (done) {
            ControlOutcome.Completed -> {
                // 车端遥测滞后几秒，先按指令语义翻转本地信号，否则点了"上锁"仍显示未上锁。
                _state.update { current ->
                    current.copy(runningCommand = null,
                        // 锁存动作由状态翻转给反馈；瞬时动作没有可翻转状态，用短提示证明已发出。
                        controlMessage = if (command.momentary) "「${command.label}」已执行" else null,
                        controlFailed = false,
                        status = current.status?.let {
                            it.copy(signals = StatusMapper.optimisticSignals(it.signals, command.label))
                        },
                    )
                }
                viewModelScope.launch { if (!signedOut && epoch == sessionEpoch) load(false) }
            }

            is ControlOutcome.Sent -> _state.update {
                // 瞬时动作已发出、但无法回读执行结果：不翻转车状态，只给一句会消失的提示。
                it.copy(runningCommand = null, controlMessage = done.message, controlFailed = false)
            }

            is ControlOutcome.Ignored -> _state.update {
                it.copy(runningCommand = null, controlMessage = done.reason, controlFailed = false)
            }

            is ControlOutcome.Queued -> _state.update {
                // 确定没送达但已回到队列：不是失败，也不翻转车状态，等网络恢复后 Worker 补发。
                it.copy(runningCommand = null, controlMessage = done.message, controlFailed = false)
            }

            is ControlOutcome.Unconfirmed -> {
                // 不翻转任何车状态：拿到"执行确认"之前，门锁/空调仍是遥测里的旧值。
                // 提示卡从镜像读取（与小组件/磁贴同一份记录），并保持到裁决出终态。
                _state.update { current ->
                    current.copy(runningCommand = null,
                        controlMessage = null,
                        controlFailed = false,
                        verification = mirror.peek()?.verification,
                        verificationExtraCount = mirror.peek()?.verificationExtraCount ?: 0,
                    )
                }
                viewModelScope.launch { delay(3_000); if (!signedOut && epoch == sessionEpoch) load(false) } // 遥测佐证后补拉一次，让裁决结案
            }

            is ControlOutcome.Failed -> {
                // 分类器已经给出"是否需要重新输入密码"，不再靠文案里有没有"密码"来猜。
                if (done.failure.needsPassword) useCases.executeControl.forgetPassword()
                _state.update {
                    it.copy(runningCommand = null, controlMessage = done.message, controlFailed = true)
                }
            }
        }
        // 控车后只更新控制字段；SOC/续航/位置仍由 start() 的轮询和用户下拉刷新。
    }

    private fun dismissControlMessage() {
        val vin = _state.value.vehicle?.vin ?: _state.value.status?.vin.orEmpty()
        mirror.clearControlMessage(vin)
        _state.update { it.copy(controlMessage = null, controlFailed = false) }
    }

    /** 用户看过"未生效/无法确认"的终态：撤掉提示卡，下次操作不再重复出现。 */
    private fun dismissVerification() {
        val label = _state.value.verification?.label
        when {
            label == null -> _state.update { it.copy(verification = null) }
            else -> {
                // 只清当前这条：若还有另一条 WAITING 藏在附加集合里，StatusMirror 会把它顶上来。
                // 以前无参 clear 会把整组待确认标记一起清掉，后台第二指令的结论就再也画不出来。
                val vin = _state.value.vehicle?.vin ?: _state.value.status?.vin.orEmpty()
                mirror.clearVerification(label, vin)
                val snapshot = mirror.peek()
                _state.update {
                    it.copy(
                        verification = snapshot?.verification,
                        verificationExtraCount = snapshot?.verificationExtraCount ?: 0,
                    )
                }
            }
        }
    }

    /**
     * 首帧先吃本地缓存。
     *
     * 以前 [HomeUiState.loading] 初始就是 true、`start()` 又先走一次网络请求，
     * 而取车况要先拉车辆列表、再拉车况，两跳网络之前首页只有骨架屏——用户看到的
     * "空白一会"就是这段。这里用会话里的 vin + 镜像快照先组一份车况，
     * 把骨架换成真界面、控车按钮随即可用；网络返回后 [load] 会正常覆盖。
     *
     * 只在网络还没回来时填充（`vehicle/status` 仍为空），避免慢的缓存读把新数据冲掉。
     */
    private suspend fun seedFromCache() {
        if (signedOut) return
        val epoch = sessionEpoch
        val stored = runCatching { useCases.session.snapshot() }.getOrNull() ?: return
        if (signedOut || epoch != sessionEpoch) return
        if (stored.selectedVin.isBlank()) return
        val snapshot = runCatching { mirror.peekOnIo() }.getOrNull() ?: return
        // 快照带 vin 时只认当前这台车；旧版本写的快照没有 vin，按同车处理。
        if (snapshot.vin.isNotBlank() && snapshot.vin != stored.selectedVin) return
        if (signedOut || epoch != sessionEpoch) return
        val vehicle = Vehicle(
            vin = stored.selectedVin,
            carType = stored.selectedCarType,
            nickname = stored.selectedNickname.ifBlank { snapshot.name },
        )
        _state.update { current ->
            if (signedOut || epoch != sessionEpoch || current.status != null || current.vehicle != null) {
                current
            } else {
                current.copy(
                    loading = false,
                    vehicle = vehicle,
                    status = StatusMapper.fromSnapshot(snapshot, stored.selectedVin),
                    updatedAtMs = snapshot.updatedAtMs,
                    statusSource = HomeStatusSource.CACHE,
                    uncertainCommand = snapshot.uncertainLabel,
                    verification = snapshot.verification,
                    verificationExtraCount = snapshot.verificationExtraCount,
                    controlMessage = snapshot.controlMessage,
                    controlFailed = snapshot.controlFailed,
                )
            }
        }
    }

    private suspend fun loadSinceCharge() {
        val epoch = sessionEpoch
        _state.loadLocalSinceCharge(useCases) { !signedOut && epoch == sessionEpoch }
    }

    private suspend fun load(showRefreshIndicator: Boolean = false) {
        if (!loadGate.begin(showRefreshIndicator)) {
            // 已有请求在途：只登记“结束后补跑”，不在同一时刻再开一条连接。
            if (showRefreshIndicator && !_state.value.refreshing) {
                _state.update { it.copy(refreshing = true) }
            }
            return
        }
        try {
            loadOnce(showRefreshIndicator)
        } finally {
            val queuedShowIndicator = loadGate.end()
            if (queuedShowIndicator != null && !signedOut) {
                viewModelScope.launch { load(queuedShowIndicator) }
            }
        }
    }

    private suspend fun loadOnce(showRefreshIndicator: Boolean) {
        if (showRefreshIndicator) _state.update { it.copy(refreshing = true) }
        if (signedOut) {
            if (showRefreshIndicator) _state.update { it.copy(refreshing = false) }
            return
        }
        val epoch = sessionEpoch
        val token = ++loadToken
        val wasCharging = _state.value.status?.isCharging
        val wasOdometer = _state.value.status?.odometerKm
        val result = statusRefresh.execute(_state.value.vehicle)
        // 退出/切车/重登都可能发生在请求返回前：signedOut、代次、loadToken 任一不符，旧结果都不能写 UI。
        // 同一会话内 loadToken 还能挡住“下拉刷新比轮询晚返回”的覆盖。
        if (signedOut || epoch != sessionEpoch || token != loadToken) return
        // 同一次结果里的控车相位必须来自同一份镜像快照；分 5 次 peek 可能被后台写入插队。
        val mirrorSnapshot = mirror.peek()
        when (result) {
            is VehicleStatusResult.Loaded -> consecutiveFailures = 0
            is VehicleStatusResult.Failed ->
                consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(MAX_TRACKED_FAILURES)
            else -> consecutiveFailures = 0
        }
        _state.update { it.afterStatusResult(result, mirrorSnapshot) }
        reloadSinceChargeIfNeeded(result, signedOut, wasCharging, wasOdometer, _state.value) { viewModelScope.launch { loadSinceCharge() } }
    }

    /** 进入页面读一次轮询间隔；之后只由 settings 流更新。 */
    private suspend fun pollIntervalSeconds(): Int =
        runCatching { useCases.settings.snapshot().pollSeconds }
            .getOrDefault(AppSettings.DEFAULT_POLL_SECONDS)
            .coerceIn(5, 600)

    private companion object {
        /** 即使车况没变化，也至少这个间隔把时间戳推给小组件/磁贴一次。 */
        const val WIDGET_PUSH_INTERVAL_MS = 60_000L

        /** 连续失败只统计到 8× 退避，更多次数不再增加等待。 */
        const val MAX_TRACKED_FAILURES = 4
    }
}
