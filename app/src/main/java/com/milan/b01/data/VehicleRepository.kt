package com.milan.b01.data

import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * 车辆与车况读取。
 *
 * 凭证来自 [SessionRepository]；网关 token 过期时自动续期一次并写回。
 * 所有方法都是阻塞式，调用方负责切到 IO 线程。
 */
class VehicleRepository(
    private val session: SessionRepository,
    private val api: AuthApi = AuthApi(),
) {

    private data class Credentials(val stored: StoredSession, val old: OldAuth, val gateway: GatewayAuth)

    /** appRegion 在会话内复用，避免每次车况都多打一次路由请求。 */
    private var cachedRegion: String = ""

    private suspend fun credentials(): Credentials {
        val stored = session.session.first() ?: throw ApiException("登录已失效，请重新登录", stage = "session")
        return Credentials(stored, stored.toOldAuth(), stored.toGatewayAuth())
    }

    /** 车辆列表，返回首台（多车按接口顺序）。 */
    suspend fun listVehicles(): List<Vehicle> {
        val creds = refreshIfNeeded(credentials())
        val body = attempt(creds) {
            api.listVehicles(creds.old, creds.gateway, creds.stored.deviceId)
        }.second
        return parseVehicles(body)
    }

    /** 车况快照。 */
    suspend fun loadStatus(vin: String, carType: String): VehicleStatus {
        val creds = credentials()
        val region = region(creds, vin, carType)
        val signals = attempt(creds) {
            api.querySignals(creds.old, creds.gateway, creds.stored.deviceId, vin, carType, region)
        }.second
        return StatusMapper.map(vin, System.currentTimeMillis(), SignalTable.decode(toJson(signals)))
    }

    /**
     * 能耗与里程报表。
     *
     * 明细接口是主体；构成与排行属于增强项，单独失败不影响整体展示。
     * 三个接口都在旧业务网关 appgateway，不走 appRegion。
     */
    suspend fun loadEnergy(vin: String, carType: String, nowMs: Long = System.currentTimeMillis()): EnergyReport {
        val creds = refreshIfNeeded(credentials())
        val (fresh, detail) = attempt(creds) {
            api.energyDetail(creds.old, creds.gateway, creds.stored.deviceId, vin, carType)
        }
        val weekAgo = nowMs - 7L * 24 * 60 * 60 * 1000
        val composition = runCatching {
            api.lastWeekEnergy(fresh.old, fresh.gateway, fresh.stored.deviceId, vin, carType, weekAgo, nowMs)
        }.getOrNull()
        val rank = runCatching {
            api.weeklyRank(fresh.old, fresh.gateway, fresh.stored.deviceId, vin, carType)
        }.getOrNull()
        return EnergyParser.parse(detail, composition, rank, nowMs)
    }

    /**
     * 下发控车指令并等待服务端执行确认。
     *
     * 轮询节奏对齐 leapauto ControlResultPollingPolicy：
     * 首次等待 500ms，之后每 500ms 一次，最长约 24s。
     */
    suspend fun sendControl(vin: String, carType: String, command: ControlCommand, opPassword: String = ""): String {
        val creds = credentials()
        val region = region(creds, vin, carType)
        val msgId = attempt(creds) {
            api.sendControl(
                old = creds.old,
                gateway = creds.gateway,
                deviceId = creds.stored.deviceId,
                vin = vin,
                carType = carType,
                appRegion = region,
                command = command,
                opPassword = opPassword,
            )
        }.second
        if (msgId.isBlank()) {
            return trunkVerification(vin, carType, command) ?: "${command.label}：指令已下发（无回执号）"
        }
        repeat(CONTROL_POLL_ATTEMPTS) { index ->
            delay(if (index == 0) CONTROL_FIRST_DELAY_MS else CONTROL_POLL_INTERVAL_MS)
            val result = runCatching {
                api.queryControlResult(
                    old = creds.old,
                    gateway = creds.gateway,
                    deviceId = creds.stored.deviceId,
                    vin = vin,
                    carType = carType,
                    appRegion = region,
                    msgId = msgId,
                )
            }.getOrNull()
            if (result?.confirmed == true) {
                return if (result.state.isBlank()) "${command.label}：已完成" else "${command.label}：${result.state}"
            }
        }
        return trunkVerification(vin, carType, command) ?: "${command.label}：指令已下发，车辆尚未回执"
    }

    /**
     * 后备箱类指令用遥测二次确认（对齐 leapauto ControlService.refreshTrunkStateUntilTarget）：
     * 网关回执只代表"指令收下了"，必须以 bbcmBackDoorStatus 的实际变化为准。
     * 其它指令返回 null，表示不需要额外确认。
     */
    private suspend fun trunkVerification(vin: String, carType: String, command: ControlCommand): String? {
        val target = when (command.label) {
            "开后备箱" -> TRUNK_OPEN
            "关后备箱" -> TRUNK_CLOSED
            else -> return null
        }
        repeat(TRUNK_TELEMETRY_MAX_ATTEMPTS) { index ->
            delay(if (index == 0) CONTROL_FIRST_DELAY_MS else CONTROL_POLL_INTERVAL_MS)
            val observed = runCatching { loadStatus(vin, carType).signals["bbcmBackDoorStatus"] }
                .getOrNull()
                ?.trim()
            if (observed == target) return "${command.label}：已完成（车辆状态已确认）"
        }
        return "${command.label}：指令已下发，车辆尚未回报后备箱状态"
    }

    private suspend fun region(creds: Credentials, vin: String, carType: String): String {
        cachedRegion.takeIf { it.isNotBlank() }?.let { return it }
        val resolved = attempt(creds) {
            api.getCarRoute(creds.old, creds.gateway, creds.stored.deviceId, vin, carType)
        }.second
        cachedRegion = resolved.appRegion
        return cachedRegion
    }

    private suspend fun <T> attempt(creds: Credentials, block: () -> T): Pair<Credentials, T> {
        val result = runCatching { block() }
        if (result.isSuccess) return creds to result.getOrThrow()
        if (!isAuthFailure(result.exceptionOrNull())) throw (result.exceptionOrNull() as? Exception ?: ApiException("请求失败"))
        return refresh(creds) to block()
    }

    private suspend fun refresh(creds: Credentials): Credentials {
        val renewed = api.refreshGateway(creds.old, creds.gateway, creds.stored.deviceId)
        session.updateGateway(renewed)
        return creds.copy(gateway = renewed)
    }

    private suspend fun refreshIfNeeded(creds: Credentials): Credentials {
        val expiresAt = creds.gateway.expiresAtMs
        val soon = expiresAt > 0 && expiresAt - System.currentTimeMillis() < 60_000
        if (!soon) return creds
        return runCatching { refresh(creds) }.getOrDefault(creds)
    }

    private fun isAuthFailure(error: Throwable?): Boolean {
        val api = error as? ApiException ?: return false
        if (api.httpStatus == 401 || api.httpStatus == 403) return true
        val text = api.message.orEmpty()
        return Regex("code=(401|403)|token|登录|鉴权|过期|失效", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    private fun parseVehicles(json: JSONObject): List<Vehicle> {
        val found = ArrayList<Vehicle>()
        collectObjects(json) { candidate ->
            val vin = candidate.optString("vin")
            vin.length >= 8
        }.distinctBy { it.optString("vin") }.forEach { node ->
            val carType = node.optString("carType").ifEmpty { node.optString("cartype") }
                .ifEmpty { node.optString("model") }
            val nickname = node.optString("vehicleName")
                .ifEmpty { node.optString("carName") }
                .ifEmpty { node.optString("nickName") }
                .ifEmpty { node.optString("nickname") }
                .ifEmpty { node.optString("licensePlate") }
            found += Vehicle(vin = node.optString("vin"), carType = carType, nickname = nickname)
        }
        return found
    }

    private fun collectObjects(root: Any?, predicate: (JSONObject) -> Boolean): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> {
                    if (predicate(value)) out += value
                    value.keys().forEach { walk(value.opt(it)) }
                }
                is JSONArray -> (0 until value.length()).forEach { walk(value.opt(it)) }
            }
        }
        walk(root)
        return out
    }

    private companion object {
        const val CONTROL_FIRST_DELAY_MS = 500L
        const val CONTROL_POLL_INTERVAL_MS = 500L
        const val CONTROL_POLL_ATTEMPTS = 48
        const val TRUNK_TELEMETRY_MAX_ATTEMPTS = 11
        const val TRUNK_OPEN = "1"
        const val TRUNK_CLOSED = "0"
    }

    private fun toJson(signals: Map<String, String>): JSONObject {
        val json = JSONObject()
        signals.forEach { (k, v) -> json.put(k, v) }
        return json
    }
}
