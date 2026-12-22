package com.milan.b01.domain

import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.StatusMirrorKeys
import com.milan.b01.data.StatusOptimism
import com.milan.b01.data.StoredSession
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleCapabilityStore
import com.milan.b01.data.VehicleRepository
import com.milan.b01.data.VehicleStatus
import com.milan.b01.util.ignoreFailure
import com.milan.b01.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 一次车况刷新的产物。
 *
 * [observed] 是服务端解析结果，落采样用它（乐观状态不能进历史，否则历史会被用户的点击污染）；
 * [effective] 叠加了控车后的乐观状态，只给当前这一帧界面用；镜像落盘仍写 [observed]，
 * 小组件在读取时由 ControlPhaseStore 的 effect 叠加，effect 过期就回到真实遥测。
 */
data class VehicleStatusSnapshot(
    val vehicle: Vehicle,
    val observed: VehicleStatus,
    val effective: VehicleStatus,
)

/** 车况刷新的结果分支；调用方按分支决定重试、提示还是静默。 */
sealed interface VehicleStatusResult {
    data object NotLoggedIn : VehicleStatusResult

    data class NoVehicle(val message: String) : VehicleStatusResult

    data class Failed(val message: String) : VehicleStatusResult

    data class Loaded(val snapshot: VehicleStatusSnapshot) : VehicleStatusResult
}

/**
 * 车况的唯一取数入口：解析会话 → 选车 → 取快照 → 叠加乐观状态 → 写镜像 → 落采样 → 刷新桌面。
 *
 * 之前这条路径在三个地方各写了一遍，小差异还都算"特性"：
 * `StatusRefreshWorker` 走异常/重试，首页轮询自己算 60 秒推送节流，清空缓存后没人补刷新。
 * 收敛到一个类之后，[throttle] 成了唯一的节流开关：
 * 首页持有 60 秒窗口（30 秒一轮，没变化就不重建 RemoteViews），后台与小组件每次推（窗口 0）。
 */
class RefreshVehicleStatusUseCase internal constructor(
    private val mirror: ControlMirror,
    /** 会话快照端口；生产由 [SessionRepository.snapshot] 提供，测试可注入计数 fake。 */
    private val sessionSnapshot: suspend () -> StoredSession?,
    /** 切车端口；生产由 [SessionRepository.selectVehicle] 提供。 */
    private val sessionSelectVehicle: suspend (String, String, String) -> Unit,
    private val vehicles: VehicleRepository,
    private val cache: StatusCache,
    private val history: HistoryRepository,
    /** 裁决“发了但不知道结果”的指令。放在这条链路上，三个入口（Worker/首页/小组件）自动都有。 */
    private val adjudicate: AdjudicateUncertainCommandsUseCase,
    /** 桌面刷新端口；由 [com.milan.b01.app.di.AppUseCases] 注入。 */
    private val surfaceNotifier: SurfaceNotifier,
    /**
     * 推送节流：状态可见、可注入，调用方按自己的窗口持有。
     * 0 表示每次都推。
     */
    private val throttle: SurfacePushThrottle,
    /**
     * 从队列活动行反推展示相位；传 null 的旧测试/旧入口保持纯刷新行为。
     * 放在车况链路而不是每次点击：车况刷新本来就是“重新读真值”的时机。
     */
    private val reconcile: ReconcileControlPhasesUseCase? = null,
    /**
     * 产品通知端口；只接收本次成功刷新得到的原始遥测，失败/回放/旧会话不会触发。
     * 默认 null，保持旧测试与不关心通知的调用方不变。
     */
    private val alerts: VehicleAlertSink? = null,
    /** 车辆列表解析后的能力缓存；首页/后台每次解析都刷新，系统入口入队时同步读。 */
    private val capabilities: VehicleCapabilityStore? = null,
    /** 可注入的时钟，让去重窗口能在纯 JVM 上被测。 */
    private val nowMs: () -> Long = System::currentTimeMillis,
    /**
     * 同车窗口去重。
     *
     * 默认每个实例一份（旧测试/独立入口的语义）；生产装配必须由 `AppUseCases`
     * 注入**同一个**进程级实例，否则首页与后台 Worker 仍是两条并发请求，
     * 晚返回的旧帧照样能覆盖镜像。见 [sharedDedupe]。
     */
    private val dedupe: RefreshDedupe = RefreshDedupe(windowMs = DEDUPE_WINDOW_MS, nowMs = nowMs),
) {

    /**
     * 生产构造：会话读写走 [SessionRepository]。主构造把这两件事收窄成函数端口，
     * 只为了让单测能数清一轮刷新读了几次会话快照；生产装配与既有调用点零改动。
     */
    constructor(
        mirror: ControlMirror,
        session: SessionRepository,
        vehicles: VehicleRepository,
        cache: StatusCache,
        history: HistoryRepository,
        adjudicate: AdjudicateUncertainCommandsUseCase,
        surfaceNotifier: SurfaceNotifier,
        throttle: SurfacePushThrottle,
        reconcile: ReconcileControlPhasesUseCase? = null,
        alerts: VehicleAlertSink? = null,
        capabilities: VehicleCapabilityStore? = null,
        nowMs: () -> Long = System::currentTimeMillis,
        dedupe: RefreshDedupe = RefreshDedupe(windowMs = DEDUPE_WINDOW_MS, nowMs = nowMs),
    ) : this(
        mirror = mirror,
        sessionSnapshot = { session.snapshot() },
        sessionSelectVehicle = { vin, carType, nickname ->
            session.selectVehicle(vin, carType, nickname)
        },
        vehicles = vehicles,
        cache = cache,
        history = history,
        adjudicate = adjudicate,
        surfaceNotifier = surfaceNotifier,
        throttle = throttle,
        reconcile = reconcile,
        alerts = alerts,
        capabilities = capabilities,
        nowMs = nowMs,
        dedupe = dedupe,
    )

    /**
     * 车况刷新入口，带**同车窗口去重**。
     *
     * 首页 30 秒轮询、控车收尾、`StatusRefreshWorker`、小组件生命周期广播经常在同一个瞬间
     * 各触发一次。以前四条路径并发打到网关，除了多一份流量，更麻烦的是晚返回的那条会把
     * 旧响应写进镜像和桌面。现在由 [RefreshDedupe] 串行化：非强制调用在窗口内复用上一次结果；
     * 用户下拉刷新（`forceSurfacePush = true`）平时穿透，恰好遇到在途刷新时等它成功并复用，
     * 在途失败才真的重试，保证“我现在就要最新”不被吞掉。
     *
     * @param vehicle 已知车辆（首页缓存了就不必每轮都拉车辆列表）；null 时自行解析。
     * @param forceSurfacePush 用户主动刷新（下拉）传 true：跳过桌面推送节流窗口；
     *   去重窗口仍生效，但若恰有在途刷新则等它成功并复用，失败才重新取数。
     */
    suspend fun execute(
        vehicle: Vehicle? = null,
        forceSurfacePush: Boolean = false,
    ): VehicleStatusResult = dedupe.run(vin = vehicle?.vin, force = forceSurfacePush) {
        refresh(vehicle, forceSurfacePush)
    }

    private suspend fun refresh(
        vehicle: Vehicle? = null,
        forceSurfacePush: Boolean = false,
    ): VehicleStatusResult {
        var expectedAccount: String? = null
        var expectedVin: String? = null
        var expectedEpoch: Long? = null
        var fence: SessionFence? = null
        var stored: StoredSession? = null
        var live: StoredSession? = null
        return try {
            stored = sessionSnapshot() ?: return VehicleStatusResult.NotLoggedIn
            expectedAccount = stored.accountId
            expectedEpoch = stored.sessionEpoch
            val accountFence = stored.fenceFor(stored.selectedVin)
            // 首页缓存的车辆只有在仍是当前选中车时才能复用；否则会出现“用户已切到 B 车，
            // 首页却继续请求 A 车，并把 selectedVin 又写回 A”的回退。
            val cached = vehicle?.takeIf {
                stored.selectedVin.isBlank() || it.vin == stored.selectedVin
            }
            val target = cached ?: resolve(stored) ?: return noVehicle(accountFence, forceSurfacePush)
            expectedVin = target.vin
            // 会话里没记当前车（或记的车不在这台账号下）时顺手纠正，避免每个入口都要各判一次。
            if (target.vin != stored.selectedVin) {
                sessionSelectVehicle(target.vin, target.carType, target.nickname)
            }
            // 发送前钉住账号 + 目标车 + 登录代次；取数、裁决、写快照之间任何一次切号/重登都失效。
            fence = stored.fenceFor(target.vin)
            // 先按 DB 活动行校正一次镜像相位：进程重启/队列被清后，镜像可能还停在
            // “执行中/已排队”，按钮已被 activeCount 挡住却看不到可解释的终态。
            ignoreFailure { reconcile?.execute() }
            val observed = withContext(Dispatchers.IO) { vehicles.loadStatus(target.vin, target.carType) }
            // 取数期间可能已经退出登录/换号/切车。旧请求的副作用（写镜像、落历史、刷小组件）
            // 绝不能回灌到新会话；一轮内只在这里重读一次会话，裁决与写快照前的核对复用这一版。
            live = liveSession()
            if (live == null || live.accountId != stored.accountId || live.sessionEpoch != stored.sessionEpoch) {
                return VehicleStatusResult.NotLoggedIn
            }
            if (live.selectedVin.isNotBlank() && live.selectedVin != target.vin) {
                return VehicleStatusResult.NoVehicle("车辆已切换，这次刷新已取消")
            }
            // 车端遥测滞后期间，按最近一次成功的指令语义显示，避免"点了通风仍显示已关闭"。
            // 必须连 locked / chargeState 等派生字段一起套：只补 signals 时首页锁图标仍读旧
            // locked，下一轮轮询会把点击时翻过去的状态打回原样——这正是"车况更新了还没变化"。
            //
            // 但这帧遥测如果已经晚于 effect 写入，就必须以遥测为准：解锁成功后车端回报
            // locked=false，而镜像里可能还留着更早的"上锁成功"effect。只按 TTL 应用会让
            // 首页/小组件一起被旧推断盖回去，表现为"车已经解锁了，界面还说已上锁"。
            val effect = mirror.activeEffect(target.vin)
            val effectAt = mirror.activeEffectAt(target.vin)
            val effectBoundId = mirror.activeEffectBoundId(target.vin)
            val dataAt = StatusOptimism.dataTime(
                capturedAtMs = observed.capturedAtMs,
                receivedAtMs = observed.receivedAtMs,
                capturedAtSource = observed.capturedAtSource,
            )
            val telemetryWins = StatusOptimism.telemetryWins(
                boundId = effectBoundId,
                issuedAtMs = effectAt,
                nowMs = nowMs(),
                ttlMs = StatusMirrorKeys.EFFECT_TTL_MS,
                dataAtMs = dataAt,
                sameVin = true,
            )
            val effective = if (effect == null || telemetryWins) {
                observed
            } else {
                StatusOptimism.applyTo(observed, effect)
            }
            val name = target.nickname.ifBlank { DEFAULT_NAME }
            // 裁决必须在**写快照之前**：它要读的是这一轮刚拿到的原始遥测，
            // 而不是上一次写进镜像的（可能已被乐观状态改写的）值。
            var adjudication = AdjudicationReport.NONE
            ignoreFailure {
                adjudication = adjudicate.execute(observed, sessionEpoch = fence.epoch)
            }
            // 裁决可能也走了 IO；写快照/刷新桌面前再确认一次，别让旧会话的裁决推动新账号的展示。
            // 这一版 live 同时交给 pushIfDue 当写侧栅栏，一轮总共最多读三次会话（原 4~6 次）。
            live = liveSession()
            if (!fence.matches(live)) return VehicleStatusResult.NotLoggedIn
            // 落库只写原始遥测：effect 是给当前这一帧的展示推断，写完就过期。如果把
            // effective 写进镜像，60 秒后 effect 已失效、镜子里却还留着"已上锁/充电中"，
            // 小组件会一直显示车端从未回报过的状态，下一次控车的 preState 也会把推断
            // 当成下发前的真值。需要翻面的那一帧由 ControlPhaseStore 的 effect + 重绘负责。
            val pushed = pushIfDue(
                observed,
                name,
                fence = fence,
                sessionSnapshot = live,
                force = forceSurfacePush,
            )
            // 裁决撤掉了"结果确认中"但本轮没达到推送阈值时，界面不会自己变——补一条事件。
            if (adjudication.changed && !pushed) {
                surfaceNotifier.publish(SurfaceEvent.Telemetry(target.vin, "adjudication"))
            }
            // 采样有自己的去重（SOC/状态不变时 30 分钟才落一条），保持每轮调用；
            // 写失败（磁盘满/数据库锁）不影响本次展示。
            ignoreFailure { history.record(observed) }
            // 通知是刷新后的旁路：失败不能把一次成功的车况刷新改成 Failed。
            // 只传 observed，不传叠加了控车乐观状态的 effective——通知不能说“已充满”是用户点出来的。
            try {
                alerts?.onStatus(observed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 通知渠道/权限/存储异常都不影响车况主链路。
            }
            VehicleStatusResult.Loaded(VehicleStatusSnapshot(target, observed, effective))
        } catch (e: CancellationException) {
            // 被系统取消（进程回收 / 切页）不是业务失败，别写成"同步失败"。
            throw e
        } catch (e: Exception) {
            // 失败文案也是写进共享镜像的副作用；账号/车辆已切换时不能把旧请求的错误
            // 盖到新账号的小组件与首页上。核对复用本轮已读到的会话（取数后读到的 live；
            // 取数前就失败则用顶部 stored），不再额外重读。
            val check = live ?: stored
            if (expectedAccount != null &&
                (
                    check == null ||
                        check.accountId != expectedAccount ||
                        (expectedEpoch != null && check.sessionEpoch != expectedEpoch)
                    )
            ) {
                return VehicleStatusResult.NotLoggedIn
            }
            if (expectedVin != null && check?.selectedVin?.isNotBlank() == true &&
                check.selectedVin != expectedVin
            ) {
                return VehicleStatusResult.NoVehicle("车辆已切换，这次刷新已取消")
            }
            val message = e.message ?: "读取车况失败"
            ignoreFailure {
                pushIfDue(
                    status = null,
                    name = null,
                    error = message,
                    fence = fence,
                    sessionSnapshot = check,
                    vin = expectedVin,
                    force = forceSurfacePush,
                )
            }
            VehicleStatusResult.Failed(message)
        }
    }

    private suspend fun liveSession(): StoredSession? = try {
        sessionSnapshot()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun noVehicle(fence: SessionFence?, force: Boolean): VehicleStatusResult {
        val live = liveSession()
        if (fence?.matches(live) != true) return VehicleStatusResult.NotLoggedIn
        val message = "账号下没有可用的车辆"
        ignoreFailure {
            pushIfDue(
                status = null,
                name = null,
                error = message,
                fence = fence,
                sessionSnapshot = live,
                vin = fence.vin.takeIf { it.isNotBlank() },
                force = force,
            )
        }
        return VehicleStatusResult.NoVehicle(message)
    }

    private suspend fun resolve(stored: com.milan.b01.data.StoredSession): Vehicle? = withContext(Dispatchers.IO) {
        val list = vehicles.listVehicles()
        capabilities?.save(stored.accountId, list)
        list.firstOrNull { it.vin == stored.selectedVin } ?: list.firstOrNull()
    }

    /**
     * 按节流规则决定这次要不要重写快照 + 重建小组件/三个磁贴。
     *
     * 车况没变化时不再全量副作用：RemoteViews 重建 + 跨进程广播 + 磁盘写，
     * 30 秒一轮纯耗电。失败也要推（否则小组件会一直显示上一次的"已上锁"）。
     */
    private suspend fun pushIfDue(
        status: VehicleStatus?,
        name: String?,
        error: String? = null,
        fence: SessionFence? = null,
        vin: String? = null,
        sessionSnapshot: StoredSession? = null,
        force: Boolean = false,
    ): Boolean {
        // 快照写盘/桌面广播也是副作用；会话已经换了就整段跳过。
        if (fence != null && !fence.matches(sessionSnapshot)) return false
        val snapshot = mirror.peek()
        // 车况没变但控车相位变了（执行中→成功/失败、已排队→执行中、待确认出现/结案），
        // 桌面也得重画：否则收口那次主动刷新一旦漏掉，小组件会一直停在"执行中"。
        val phase = SurfacePhaseSignature.of(snapshot)
        val signature = status?.let {
            // freshness 是小组件顶部时间戳：只按显示到的分钟变化，
            // 补住"车况数值没变、时间往前走"时桌面不重画的问题。
            // error:none 是成功帧的显式标记：上一次失败留下的错误文案必须在
            // 本次成功写盘后触发一次重画，即使遥测字段与时间桶都没变。
            val freshness = SurfaceFreshnessSignature.of(
                updatedAtMs = it.capturedAtMs,
                lastControlAtMs = snapshot?.lastControlAtMs ?: 0L,
            )
            "${StatusSignature.of(it, name.orEmpty())}|$freshness|error:none|$phase"
        } ?: "error:$error|$phase"
        if (!throttle.shouldPush(signature, force)) return false
        // 不再额外发 Telemetry("status-push")：镜像写入本身以 ControlStateStore.commit 收尾，
        // 提交点已经发出 Refresh("commit:status:write"/"status:error")，重绘协调器会合并事件；
        // 再补一条只会让“一次刷新一条总线事件”的断言变成两条。
        if (status != null && name != null) {
            // 镜像/桌面刷新只是展示层；写失败不能让一次成功的车况刷新被外层当成网络失败，
            // 更不能把 Loaded 结果变成 Failed。写入侧还会拒绝比镜像更旧的服务端帧。
            return runCatchingCancellable { cache.write(status, name) }.getOrDefault(false)
        }
        ignoreFailure { cache.writeError(error ?: "同步失败", expectedVin = vin) }
        return true
    }

    companion object {
        private const val DEFAULT_NAME = "我的 B01"

        /**
         * 同车去重窗口。
         *
         * 必须短于首页 30 秒轮询间隔，又长到能盖住“控车收尾 + Worker 补偿 + 小组件广播”
         * 这一串相邻调用；1.5 秒已经覆盖实测的同刻抖动，再长就会吞掉用户连续两次下拉刷新之间的真实变化。
         */
        const val DEDUPE_WINDOW_MS = 1_500L

        /**
         * 进程级共享的去重器。
         *
         * 四条刷新路径（首页、`StatusRefreshWorker`、控车 Worker、前台服务）必须共用
         * 同一个实例，否则“串行化”只在自己那一路成立。`AppUseCases` 只建一次。
         */
        internal fun sharedDedupe(nowMs: () -> Long = System::currentTimeMillis): RefreshDedupe = RefreshDedupe(windowMs = DEDUPE_WINDOW_MS, nowMs = nowMs)
    }
}
