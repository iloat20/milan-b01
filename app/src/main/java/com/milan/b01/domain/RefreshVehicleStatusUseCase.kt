package com.milan.b01.domain

import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.StoredSession
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleRepository
import com.milan.b01.data.VehicleStatus
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 一次车况刷新的产物。
 *
 * [observed] 是服务端解析结果，落采样用它（乐观状态不能进历史，否则历史会被用户的点击污染）；
 * [effective] 叠加了控车后的乐观状态，界面与小组件用它。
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
class RefreshVehicleStatusUseCase(
    private val mirror: ControlMirror,
    private val session: SessionRepository,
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
) {

    /**
     * @param vehicle 已知车辆（首页缓存了就不必每轮都拉车辆列表）；null 时自行解析。
     */
    suspend fun execute(vehicle: Vehicle? = null): VehicleStatusResult {
        var expectedAccount: String? = null
        var expectedVin: String? = null
        var expectedEpoch: Long? = null
        var fence: SessionFence? = null
        return try {
        val stored = session.session.first() ?: return VehicleStatusResult.NotLoggedIn
        expectedAccount = stored.accountId
        expectedEpoch = stored.sessionEpoch
        val accountFence = stored.fenceFor(stored.selectedVin)
        // 首页缓存的车辆只有在仍是当前选中车时才能复用；否则会出现“用户已切到 B 车，
        // 首页却继续请求 A 车，并把 selectedVin 又写回 A”的回退。
        val cached = vehicle?.takeIf {
            stored.selectedVin.isBlank() || it.vin == stored.selectedVin
        }
        val target = cached ?: resolve(stored) ?: return noVehicle(accountFence)
        expectedVin = target.vin
        // 会话里没记当前车（或记的车不在这台账号下）时顺手纠正，避免每个入口都要各判一次。
        if (target.vin != stored.selectedVin) {
            session.selectVehicle(target.vin, target.carType, target.nickname)
        }
        // 发送前钉住账号 + 目标车 + 登录代次；取数、裁决、写快照之间任何一次切号/重登都失效。
        fence = stored.fenceFor(target.vin)
        val observed = withContext(Dispatchers.IO) { vehicles.loadStatus(target.vin, target.carType) }
        // 取数期间可能已经退出登录/换号/切车。旧请求的副作用（写镜像、落历史、刷小组件）
        // 绝不能回灌到新会话；先核对当前会话再进入裁决与写路径。
        val live = liveSession()
        if (live == null || live.accountId != stored.accountId || live.sessionEpoch != stored.sessionEpoch) {
            return VehicleStatusResult.NotLoggedIn
        }
        if (live.selectedVin.isNotBlank() && live.selectedVin != target.vin) {
            return VehicleStatusResult.NoVehicle("车辆已切换，这次刷新已取消")
        }
        // 车端遥测滞后期间，按最近一次成功的指令语义显示，避免"点了通风仍显示已关闭"。
        val effect = mirror.activeEffect(target.vin)
        val effective = if (effect == null) {
            observed
        } else {
            observed.copy(signals = StatusMapper.optimisticSignals(observed.signals, effect))
        }
        val name = target.nickname.ifBlank { DEFAULT_NAME }
        // 裁决必须在**写快照之前**：它要读的是这一轮刚拿到的原始遥测，
        // 而不是上一次写进镜像的（可能已被乐观状态改写的）值。
        var adjudication = AdjudicationReport.NONE
        ignoreFailure {
            adjudication = adjudicate.execute(observed, sessionEpoch = fence.epoch)
        }
        // 裁决可能也走了 IO；写快照/刷新桌面前再确认一次，别让旧会话的裁决推动新账号的展示。
        if (!fence.matches(liveSession())) return VehicleStatusResult.NotLoggedIn
        val pushed = pushIfDue(effective, name, fence = fence)
        // 裁决撤掉了"结果确认中"但本轮没达到推送阈值时，界面不会自己变——补一次。
        if (adjudication.changed && !pushed) surfaceNotifier.refresh()
        // 采样有自己的去重（SOC/状态不变时 30 分钟才落一条），保持每轮调用；
        // 写失败（磁盘满/数据库锁）不影响本次展示。
        ignoreFailure { history.record(observed) }
        VehicleStatusResult.Loaded(VehicleStatusSnapshot(target, observed, effective))
    } catch (e: CancellationException) {
        // 被系统取消（进程回收 / 切页）不是业务失败，别写成"同步失败"。
        throw e
    } catch (e: Exception) {
        // 失败文案也是写进共享镜像的副作用；账号/车辆已切换时不能把旧请求的错误
        // 盖到新账号的小组件与首页上。
        val live = liveSession()
        if (expectedAccount != null &&
            (live == null ||
                live.accountId != expectedAccount ||
                (expectedEpoch != null && live.sessionEpoch != expectedEpoch)
                )
        ) {
            return VehicleStatusResult.NotLoggedIn
        }
        if (expectedVin != null && live?.selectedVin?.isNotBlank() == true &&
            live.selectedVin != expectedVin
        ) {
            return VehicleStatusResult.NoVehicle("车辆已切换，这次刷新已取消")
        }
        val message = e.message ?: "读取车况失败"
        ignoreFailure { pushIfDue(status = null, name = null, error = message, fence = fence) }
        VehicleStatusResult.Failed(message)
    }
    }

    private suspend fun liveSession(): StoredSession? = try {
        session.session.first()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun noVehicle(fence: SessionFence?): VehicleStatusResult {
        if (fence?.matches(liveSession()) != true) return VehicleStatusResult.NotLoggedIn
        val message = "账号下没有可用的车辆"
        ignoreFailure { pushIfDue(status = null, name = null, error = message, fence = fence) }
        return VehicleStatusResult.NoVehicle(message)
    }

    private suspend fun resolve(stored: com.milan.b01.data.StoredSession): Vehicle? =
        withContext(Dispatchers.IO) {
            val list = vehicles.listVehicles()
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
    ): Boolean {
        // 快照写盘/桌面广播也是副作用；会话已经换了就整段跳过。
        if (fence != null && !fence.matches(liveSession())) return false
        val signature = status?.let { signatureOf(it, name.orEmpty()) } ?: "error:$error"
        if (!throttle.shouldPush(signature)) return false
        if (status != null && name != null) {
            // 镜像/桌面刷新只是展示层；写失败不能让一次成功的车况刷新被外层当成网络失败，
            // 更不能把 Loaded 结果变成 Failed。
            ignoreFailure { cache.write(status, name) }
        } else {
            ignoreFailure { cache.writeError(error ?: "同步失败") }
        }
        ignoreFailure { surfaceNotifier.refresh() }
        return true
    }

    /** 界面可见字段的指纹：只有这些变了，才值得重建一次 RemoteViews。 */
    private fun signatureOf(status: VehicleStatus, name: String): String = listOf(
        // VIN 必须进指纹：换到另一台同名车但 SOC/状态恰好相同时，60 秒节流会让小组件
        // 继续显示上一台车的镜像。
        status.vin,
        name,
        status.soc,
        status.rangeKm,
        status.chargeState,
        status.locked,
        status.signals["acSwitch"] ?: "",
        status.isCharging,
        status.windowOpen,
        status.sentryOn,
        status.signals["doorOpen"] ?: "",
        status.signals["bbcmBackDoorStatus"] ?: "",
    ).joinToString("|")

    private companion object {
        const val DEFAULT_NAME = "我的 B01"
    }
}
