package com.milan.b01.data

import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.HttpTransport
import com.milan.b01.protocol.MilanEndpoints
import com.milan.b01.protocol.MilanHttp
import com.milan.b01.protocol.OldAuth
import com.milan.b01.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import java.util.concurrent.ConcurrentHashMap

/**
 * 车辆与车况读取。
 *
 * 凭证来自 [SessionRepository]；网关 token 过期时自动续期一次并写回。
 * 所有方法都是阻塞式，调用方负责切到 IO 线程。
 */
class VehicleRepository(
    private val session: SessionRepository,
    private val api: AuthApi = AuthApi(
        controlTransport = HttpTransport(MilanHttp.controlClient),
    ),
) {

    private data class Credentials(val stored: StoredSession, val old: OldAuth, val gateway: GatewayAuth)

    /** appRegion 按 VIN 复用：多车时 A 车的区域不能直接拿去请求 B 车。 */
    private val cachedRegions = ConcurrentHashMap<String, String>()

    /** appCenter 按 VIN 复用：官方历史分页走这个分中心，不走固定网关。 */
    private val cachedCenters = ConcurrentHashMap<String, String>()

    /** 并发刷新网关令牌会触发 refreshToken 轮换，必须串行化，否则先刷的那份会被作废。 */
    private val refreshMutex = Mutex()
    private val regionMutex = Mutex()

    private suspend fun credentials(): Credentials {
        val stored = session.session.first() ?: throw ApiException("登录已失效，请重新登录", stage = "session")
        return Credentials(stored, stored.toOldAuth(), stored.toGatewayAuth())
    }

    /** 车辆列表，返回首台（多车按接口顺序）。 */
    suspend fun listVehicles(): List<Vehicle> {
        val body = attempt(refreshIfNeeded(credentials())) { c ->
            api.listVehicles(c.old, c.gateway, c.stored.deviceId)
        }
        return VehicleParser.parse(body)
    }

    /** 车况快照。 */
    suspend fun loadStatus(vin: String, carType: String): VehicleStatus {
        // 车况路径是首页/后台轮询的主路径，必须在取路由前主动续期：
        // 只在 401/403 的 attempt 里补救会漏掉网关用业务码返回的过期（例如 302002004），
        // 表现为“隔一段时间第一次刷新必失败，打开数据页刷新一次后又恢复”。
        val creds = refreshIfNeeded(credentials())
        val region = region(creds, vin, carType)
        val signals = attempt(creds) { c ->
            api.querySignals(c.old, c.gateway, c.stored.deviceId, vin, carType, region)
        }
        // capturedAt 必须是服务端快照时间；服务端没给时才退回接收时刻，并显式标记为不可裁决。
        // 以前这里永远用 System.currentTimeMillis()，请求完成在指令之后就把旧缓存当成新遥测。
        val serverTime = signals.capturedAtMs
        val capturedAt = serverTime ?: System.currentTimeMillis()
        return StatusMapper.map(
            vin = vin,
            capturedAtMs = capturedAt,
            signals = SignalTable.decode(signals.signals),
            capturedAtSource = if (serverTime != null) {
                CapturedAtSource.SERVER
            } else {
                CapturedAtSource.RECEIVE_TIME_FALLBACK
            },
        )
    }

    /**
     * 能耗与里程报表（对齐 leapauto 的三段式取数）。
     *
     * - 近 7 天里程 + 累计能耗 + 总里程 + 提车天数：`mileage/energy/detail`（毫秒窗口）；
     * - 综合能耗 + 周趋势 + 排名：`getLastNweeks100kmECAndRank`；
     * - 上周构成：`getLastweekEC`（秒窗口，上周一 0 点 → 上周日 23:59:59）。
     *
     * 主体失败时用"提车至今"的同一接口兜底；增强项单独失败不影响其余字段。
     * 三段都拿不到才抛错——宁可页面显示"暂无数据"，也不拿本地推算值冒充车端统计。
     */
    suspend fun loadEnergy(vin: String, carType: String, nowMs: Long = System.currentTimeMillis()): EnergyReport {
        val creds = refreshIfNeeded(credentials())
        val recentRange = DrivingRecordRange.recentMileage(nowMs)
        val lastWeekRange = DrivingRecordRange.previousWeek(nowMs)
        val sincePurchase = nowMs - 3L * 365 * 24 * 60 * 60 * 1000

        // 三段接口互不依赖，并行发出去：以前串行跑完是"三跳之和"，网络抖动时那一段
        // 直接叠成十几秒的等待，还更容易被用户当成"刷新失败"。
        // 主体那段内部仍是"近 7 天 → 提车至今"的兜底，串行只发生在它自己这一支。
        return try {
            withTimeout(ENERGY_TOTAL_TIMEOUT_MS) {
                coroutineScope {
                val mainTask = async {
                    val recent = runCatchingCancellable {
                        attempt(creds) { c ->
                            api.recentMileageEnergy(
                                old = c.old,
                                gateway = c.gateway,
                                deviceId = c.stored.deviceId,
                                vin = vin,
                                carType = carType,
                                beginTimeMs = recentRange.beginMs,
                                endTimeMs = recentRange.endMs,
                            )
                        }
                    }
                    loadEnergyMileage(
                        recent = { recent },
                        detail = {
                            runCatchingCancellable {
                                attempt(creds) { c ->
                                    api.energyDetail(
                                        old = c.old,
                                        gateway = c.gateway,
                                        deviceId = c.stored.deviceId,
                                        vin = vin,
                                        carType = carType,
                                        // 历史累计明细用秒级时间戳（近 7 天才是毫秒），混用会被当成未来区间。
                                        beginTime = sincePurchase / 1000,
                                        endTime = nowMs / 1000,
                                    )
                                }
                            }
                        },
                        nowMs = nowMs,
                    )
                }
            val weeklyTask = async {
                runCatchingCancellable {
                    attempt(creds) { c ->
                        api.weeklyRank(c.old, c.gateway, c.stored.deviceId, vin, carType)
                    }
                }.getOrNull()
            }
            val compositionTask = async {
                runCatchingCancellable {
                    attempt(creds) { c ->
                        api.lastWeekEnergy(
                            old = c.old,
                            gateway = c.gateway,
                            deviceId = c.stored.deviceId,
                            vin = vin,
                            carType = carType,
                            beginTime = lastWeekRange.beginSeconds,
                            endTime = lastWeekRange.endSeconds,
                        )
                    }
                }.getOrNull()
            }

            val (mileage, recentError) = mainTask.await()
            val weekly = weeklyTask.await()
            val composition = compositionTask.await()
            val report = EnergyParser.parse(mileage, weekly, composition, nowMs)
            if (!report.hasAnyData) {
                throw (recentError ?: ApiException("能耗数据加载失败", stage = "energy_detail"))
            }
            report
                }
            }
        } catch (e: TimeoutCancellationException) {
            // withTimeout 抛 CancellationException 子类；原样上抛会被当成切页取消，不留错误文案。
            throw ApiException("能耗数据加载超时，请稍后重试", stage = "energy_detail")
        }
    }

    /**
     * 服务端充电历史。
     *
     * 返回记录只含起止时间、电量、AC/DC 与起点坐标，没有起止 SOC；界面不能把它
     * 当成 [ChargeSession] 画 SOC 区间。分页按“本页满则继续”处理，最多 4 页。
     */
    suspend fun loadChargeHistory(
        vin: String,
        carType: String,
        days: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ServerChargeSession> {
        val creds = refreshIfNeeded(credentials())
        val window = ChargeHistoryWindow.of(nowMs, days)
        val all = withTimeout(CHARGE_TOTAL_TIMEOUT_MS) {
            attempt(creds) { c ->
                fetchChargePages(c, vin, carType, window, center(c, vin, carType))
            }
        }
        return all.distinctBy { it.startMs to it.endMs }.sortedByDescending { it.startMs }
    }

    private suspend fun fetchChargePages(        creds: Credentials,
        vin: String,
        carType: String,
        window: ChargeHistoryWindow,
        origin: String?,
    ): List<ServerChargeSession> = coroutineScope {
        val records = mutableListOf<ServerChargeSession>()
        var page = 1
        while (page <= CHARGE_MAX_PAGES) {
            val body = api.chargeHistory(
                old = creds.old,
                gateway = creds.gateway,
                deviceId = creds.stored.deviceId,
                vin = vin,
                carType = carType,
                startDate = window.startDate,
                endDate = window.endDate,
                timeZone = window.timeZone,
                pageNum = page,
                pageSize = CHARGE_PAGE_SIZE,
                origin = origin,
            )
            val batch = ServerChargeParser.parse(body, vin)
            if (batch.isEmpty()) break
            records += batch
            val total = ServerChargeParser.total(body)
            if (total != null) {
                if (records.size >= total) break
            } else if (batch.size < CHARGE_PAGE_SIZE) {
                break
            }
            page++
        }
        records
    }

    /**
     * 下发控车指令并等待服务端执行确认。
     *
     * 轮询节奏对齐 leapauto ControlResultPollingPolicy：
     * 首次等待 500ms，之后每 500ms 一次，最长约 24s。
     *
     * 返回值必须区分"确认执行"和"已发出但未确认"：后者是一条**正常返回**，
     * 不是异常，但也绝不是成功。以前两者都是一句 String，调用方只能一律写 SUCCEEDED。
     *
     * 失败也走返回类型，而不是抛异常：异常会丢掉"有没有送达/业务码/鉴权状态"这些归因信息，
     * 调用方只能把它折叠成一句 `e.message`。
     */
    suspend fun sendControl(
        vin: String,
        carType: String,
        command: ControlCommand,
        opPassword: String,
        preState: String? = null,
    ): ControlReceipt =
        try {
            withTimeout(CONTROL_TOTAL_TIMEOUT_MS) {
                dispatchControl(vin, carType, command, opPassword, preState)
            }
        } catch (e: TimeoutCancellationException) {
            // 总预算耗尽：可能已经发出，只是没等到回执；不要抛出让上层当失败重试。
            ControlReceipt.AcceptedUnconfirmed(
                msgId = null,
                reason = UnconfirmedReason.NO_CONFIRMATION,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ControlReceipt.Failed(ControlFailureClassifier.classify(e, command.label))
        }

    private suspend fun dispatchControl(
        vin: String,
        carType: String,
        command: ControlCommand,
        opPassword: String,
        preState: String?,
    ): ControlReceipt {
        val issuedAtMs = System.currentTimeMillis()
        val creds = refreshIfNeeded(credentials())
        val region = region(creds, vin, carType)
        val msgId = attempt(creds, retryOnSoftAuthFailure = false) { c ->
            api.sendControl(
                old = c.old,
                gateway = c.gateway,
                deviceId = c.stored.deviceId,
                vin = vin,
                carType = carType,
                appRegion = region,
                command = command,
                opPassword = opPassword,
            )
        }
        if (msgId.isBlank()) {
            return trunkVerification(vin, carType, command, issuedAtMs, preState)
                ?: ControlReceipt.AcceptedUnconfirmed(msgId = null, reason = UnconfirmedReason.NO_RECEIPT_ID)
        }
        // 401 时 attempt() 会刷新并重发，但新凭证只写回会话；继续用发送前的 creds 轮询
        // 会拿旧 token 连吃 401，把已经受理的指令误判成“未确认”，所以这里重读一次会话。
        val pollCreds = refreshIfNeeded(credentials())
        repeat(CONTROL_POLL_ATTEMPTS) { index ->
            delay(if (index == 0) CONTROL_FIRST_DELAY_MS else CONTROL_POLL_INTERVAL_MS)
            val result = runCatchingCancellable {
                api.queryControlResult(
                    old = pollCreds.old,
                    gateway = pollCreds.gateway,
                    deviceId = pollCreds.stored.deviceId,
                    vin = vin,
                    carType = carType,
                    appRegion = region,
                    msgId = msgId,
                )
            }.getOrNull()
            if (result?.confirmed == true) {
                return ControlReceipt.Confirmed(
                    msgId = msgId,
                    state = result.state,
                    source = ConfirmationSource.GATEWAY,
                )
            }
        }
        return trunkVerification(vin, carType, command, issuedAtMs, preState)
            ?: ControlReceipt.AcceptedUnconfirmed(msgId = msgId, reason = UnconfirmedReason.NO_CONFIRMATION)
    }

    /**
     * 后备箱类指令用遥测二次确认（对齐 leapauto）：网关回执只代表"收下了"，
     * 必须以 bbcmBackDoorStatus 的实际变化为准；其它指令返回 null。
     *
     * 只有真的看到目标状态才返回 Confirmed；等不到返回 null，由调用方落到"已发出、未确认"。
     */
    private suspend fun trunkVerification(
        vin: String,
        carType: String,
        command: ControlCommand,
        issuedAtMs: Long,
        preState: String?,
    ): ControlReceipt? {
        val target = when (command.label) {
            "开后备箱" -> TRUNK_OPEN
            "关后备箱" -> TRUNK_CLOSED
            else -> return null
        }
        val targetOpen = target == TRUNK_OPEN
        // 下发前已是目标状态，或没有下发前的证据：之后看到目标状态也不能归因给这次指令。
        if (preState != com.milan.b01.domain.ControlPreState.MISMATCH) return null
        // 交互链路不能为“等遥测”占住按钮几十秒：兜底确认有硬预算，超时按 SENT_UNCONFIRMED 交给裁决。
        return withTimeoutOrNull(TRUNK_TELEMETRY_BUDGET_MS) {
            repeat(TRUNK_TELEMETRY_MAX_ATTEMPTS) { index ->
                delay(if (index == 0) CONTROL_FIRST_DELAY_MS else CONTROL_POLL_INTERVAL_MS)
                val observed = runCatchingCancellable { loadStatus(vin, carType) }.getOrNull()
                    ?: return@repeat
                // 没有服务端采集时间，或遥测早于下发，都不能证明这次执行。
                if (!observed.hasServerCapturedAt) return@repeat
                if (observed.capturedAtMs < issuedAtMs) return@repeat
                // 不能和 "1"/"0" 全等：厂商也会给 true/open/带空格的 "1"，按 StatusMapper 归一。
                val actualOpen = StatusMapper.trunkOpen(observed.signals) ?: return@repeat
                if (actualOpen == targetOpen) {
                    return@withTimeoutOrNull ControlReceipt.Confirmed(
                        msgId = null,
                        state = "车辆状态已确认",
                        source = ConfirmationSource.TELEMETRY,
                    )
                }
            }
            null
        }
    }

    private suspend fun region(creds: Credentials, vin: String, carType: String): String {
        cachedRegions[vin]?.takeIf { it.isNotBlank() }?.let { return it }
        // 先看进程外的持久缓存：车况刷新是 30 秒一次的主链路，不能因为偶发的
        // getCarRoute 失败就整页报错，尤其不能把冷启动后的第一次刷新卡死。
        session.appRegion(vin)?.let {
            cachedRegions[vin] = it
            return it
        }
        return regionMutex.withLock {
            cachedRegions[vin]?.takeIf { it.isNotBlank() } ?: run {
                val resolved = attempt(creds) { c ->
                    api.getCarRoute(c.old, c.gateway, c.stored.deviceId, vin, carType)
                }
                cachedRegions[vin] = resolved.appRegion
                session.updateAppRegion(vin, resolved.appRegion)
                resolved.appRegion
            }
        }
    }

    /**
     * 官方的充电/行程历史分页走 `getCarRoute` 返回的 appCenter，而不是写死的
     * `appgateway.leapmotor.com`。固定网关对这两条 carownerservice 分页路由可能
     * 只做鉴权、不转发到车辆所属分中心，表现为 HTTP 200 + `result=-1 发生错误`。
     */
    private suspend fun center(creds: Credentials, vin: String, carType: String): String? {
        cachedCenters[vin]?.let { return it }
        return regionMutex.withLock {
            cachedCenters[vin] ?: runCatchingCancellable {
                api.getCarRoute(creds.old, creds.gateway, creds.stored.deviceId, vin, carType)
                    .let { it.appCenter.ifBlank { it.appRegion } }
                    .let { MilanEndpoints.requireBaseUrl(it, stage = "app_center") }
                    .also { cachedCenters[vin] = it }
            }.getOrNull()
        }
    }

    /**
     * 带一次鉴权重试的执行。
     *
     * [retryOnSoftAuthFailure] 只对"确认没执行"的失败生效：控车这类非幂等请求传 false，
     * 只有 HTTP 401/403（服务端明确拒绝，指令没落地）才允许刷新后重发。
     *
     * 关键点：重试必须使用 [refresh] 返回的**新**凭证。早先的实现把凭证在外层闭包里捕获，
     * 刷新后重试仍带旧 token，等于续期从未生效（只是把新 token 落盘，下一轮轮询才好）。
     * 因此这里把凭证作为 block 的入参传进去，调用方不可能再拿错。
     */
    private suspend fun <T> attempt(
        creds: Credentials,
        retryOnSoftAuthFailure: Boolean = true,
        block: suspend (Credentials) -> T,
    ): T {
        val result = runCatchingCancellable { block(creds) }
        result.getOrNull()?.let { return it }
        val error = result.exceptionOrNull()
        if (!isAuthFailure(error)) throw (error as? Exception ?: ApiException("请求失败"))
        if (!retryOnSoftAuthFailure && !isHardAuthFailure(error)) {
            throw (error as? Exception ?: ApiException("请求失败"))
        }
        return block(refresh(creds))
    }

    private suspend fun refresh(creds: Credentials): Credentials = refreshMutex.withLock {
        // 锁内再看一眼会话：别的协程可能已经刷过，直接复用，避免把新 token 又刷失效。
        val latest = runCatchingCancellable { session.session.first() }.getOrNull()
        if (latest != null && latest.accountId != creds.stored.accountId) {
            // 续期锁等待期间已经换号：不能拿新账号的 token 去重试旧账号请求。
            // 返回旧凭证让这次请求按失败收场，由上层按会话代次丢弃结果。
            return@withLock creds
        }
        if (latest != null && latest.accessToken.isNotBlank() &&
            latest.accessToken != creds.stored.accessToken
        ) {
            return@withLock creds.copy(stored = latest, gateway = latest.toGatewayAuth())
        }
        val renewed = api.refreshGateway(creds.old, creds.gateway, creds.stored.deviceId)
        session.updateGateway(renewed, expectedEpoch = creds.stored.sessionEpoch) // 同账号重登也必须换 epoch
        creds.copy(gateway = renewed)
    }

    private suspend fun refreshIfNeeded(creds: Credentials): Credentials {
        val expiresAt = creds.gateway.expiresAtMs
        val soon = expiresAt > 0 && expiresAt - System.currentTimeMillis() < 60_000
        if (!soon) return creds
        return runCatchingCancellable { refresh(creds) }.getOrDefault(creds)
    }

    /** 服务端明确返回 401/403：请求确定没有执行，可以安全重发。 */
    private fun isHardAuthFailure(error: Throwable?): Boolean {
        val api = error as? ApiException ?: return false
        if (api.httpStatus == 401 || api.httpStatus == 403) return true
        return Regex("code=(401|403)").containsMatchIn(api.message.orEmpty())
    }

    private fun isAuthFailure(error: Throwable?): Boolean {
        val api = error as? ApiException ?: return false
        if (api.httpStatus == 401 || api.httpStatus == 403) return true
        val text = api.message.orEmpty()
        return Regex("code=(401|403)|token|登录|鉴权|过期|失效", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    private companion object {
        const val CHARGE_PAGE_SIZE = 50
        const val CHARGE_MAX_PAGES = 4
        const val CONTROL_FIRST_DELAY_MS = 300L // 网关常在 ~0.3s 内可查，尽早拿回执
        const val CONTROL_POLL_INTERVAL_MS = 500L
        const val CONTROL_POLL_ATTEMPTS = 8
        const val TRUNK_TELEMETRY_MAX_ATTEMPTS = 6
        const val TRUNK_TELEMETRY_BUDGET_MS = 8_000L // 超时按未确认交给车况裁决

        /** 一次控车从下发到确认的总预算；必须小于 WorkManager 的 10 分钟上限。 */
        const val CONTROL_TOTAL_TIMEOUT_MS = 90_000L

        /** 能耗报表/充电历史是页面级读取：超时就交给 UI 展示可重试错误，不能无限串行。 */
        const val ENERGY_TOTAL_TIMEOUT_MS = 90_000L
        const val CHARGE_TOTAL_TIMEOUT_MS = 90_000L
        const val TRUNK_OPEN = "1"
        const val TRUNK_CLOSED = "0"
    }
}
