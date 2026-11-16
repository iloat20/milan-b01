package com.milan.b01.data

import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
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
        val route = attempt(creds) { api.getCarRoute(creds.old, creds.gateway, creds.stored.deviceId, vin, carType) }.second
        val signals = attempt(creds) {
            api.querySignals(creds.old, creds.gateway, creds.stored.deviceId, vin, carType, route.appRegion)
        }.second
        return StatusMapper.map(vin, System.currentTimeMillis(), SignalTable.decode(toJson(signals)))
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

    private fun toJson(signals: Map<String, String>): JSONObject {
        val json = JSONObject()
        signals.forEach { (k, v) -> json.put(k, v) }
        return json
    }
}
