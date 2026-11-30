package com.milan.b01.protocol

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 车辆与控车：路由、车况信号、下发指令与结果查询。
 *
 * 控车链路是**非幂等**的：只有"连接都没建立"时才换主机重试，业务错误与读超时一律原样抛出。
 */
internal class VehicleApi(private val core: AuthCore) {

    /** 车辆所属区域路由；车况接口跑在 appRegion 这个主机下。 */
    fun getCarRoute(old: OldAuth, gateway: GatewayAuth, deviceId: String, vin: String, carType: String): AuthApi.RouteInfo {
        val params = mapOf("vin" to vin)
        val headers = core.gatewayHeaders(params, deviceId, old.accountId, gateway.accessToken, gateway.signKey, vin, carType)
        val url = (ProtocolConfig.GLOBAL_HOST + ProtocolConfig.ROUTE_PATH).toHttpUrl().newBuilder()
            .addQueryParameter("vin", vin)
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val json = core.parseJson(core.execute("route", request), "route")
        if (core.businessResult(json) !in setOf(null, "0", "200")) throw core.businessError("获取车辆路由", json, "route")
        val data = json.optJSONObject("data")
        val region = MilanEndpoints.requireBaseUrl(
            data?.optString("appRegion").orEmpty(),
            stage = "route",
        )
        // appCenter 同样是远端控制的主机；这里不立即信任它，真正使用前在
        // [com.milan.b01.data.VehicleRepository.center] / EnergyApi 再校验一次。
        return AuthApi.RouteInfo(region, data?.optString("appCenter").orEmpty())
    }

    /** 车况查询：返回信号表与服务端快照时间。 */
    fun querySignals(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
    ): SignalQueryResult {
        val params = mapOf("vin" to vin)
        val headers = core.gatewayHeaders(params, deviceId, old.accountId, gateway.accessToken, gateway.signKey, vin, carType)
        val body = JSONObject().apply { put("vin", vin) }
        val baseUrl = MilanEndpoints.requireBaseUrl(appRegion, stage = "vehicle_status")
        val request = Request.Builder()
            .url(baseUrl + ProtocolConfig.STATUS_PATH)
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val json = core.parseJson(core.execute("vehicle_status", request), "vehicle_status")
        if (core.businessResult(json) !in setOf(null, "0", "200")) {
            throw core.businessError("获取车况", json, "vehicle_status")
        }
        val signalMap = findSignalMapObject(json)
            ?: throw ApiException("车况接口未返回 signalMap", stage = "vehicle_status")
        return SignalQueryResult(
            signals = signalMap.toSignalMap(),
            capturedAtMs = findSignalTime(json, signalMap),
        )
    }

    /**
     * 驻车实景环视照片信息：`data.fileUrl` + `data.uploadTime`。
     *
     * 只读接口，主机按官方客户端顺序回落（iov-api → 旧业务网关 → appRegion）；
     * 三个主机都没有可信直链时返回 null——界面显示"暂无驻车照片"，不弹错误。
     */
    fun parkingPhoto(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
    ): JSONObject? {
        val params = mapOf("vin" to vin)
        val region = runCatching {
            MilanEndpoints.requireBaseUrl(appRegion, stage = "parking_photo")
        }.getOrNull()
        val hosts = (listOf(
            ProtocolConfig.IOV_HOST,
            ProtocolConfig.OLD_BUSINESS_HOST,
        ) + listOfNotNull(region)).distinct()
        var last: Exception? = null
        for (host in hosts) {
            try {
                val json = core.oldGetJson(
                    host, ProtocolConfig.CHASSIS_PHOTO_PATH, params,
                    old, gateway, deviceId, vin, carType, "parking_photo",
                )
                if (core.businessResult(json) !in setOf(null, "0", "200")) {
                    last = core.businessError("读取驻车照片", json, "parking_photo")
                    continue
                }
                json.optJSONObject("data")?.let { return it }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        // 照片是可选项：全部失败不是错误路径，返回 null 让界面走空态。
        // 只有"登录真的失效"才把 401 抛出去，让上层统一走重新登录。
        val failure = last
        if (failure is ApiException && failure.httpStatus == 401) throw failure
        return null
    }

    /** 车况原始响应里 signalMap 的位置随车型变化，按结构嗅探。 */
    private fun findSignalMapObject(value: Any?): JSONObject? {        val direct = when (value) {
            is JSONObject -> value.optJSONObject("signalMap") ?: value.optJSONObject("data")?.optJSONObject("signalMap")
            else -> null
        }
        direct?.let { return it }
        return findObject(value) { candidate ->
            val keys = candidate.keys().asSequence().toList()
            keys.isNotEmpty() && keys.count { it.all(Char::isDigit) } * 2 >= keys.size
        }
    }

    /**
     * 服务端快照时间可能藏在 signalMap、data 或响应根上；不同车型字段名不完全一致。
     *
     * 只接受看起来像 2000–2100 年之间的 epoch（秒或毫秒）。解析不出来就返回 null，
     * 由调用方明确落“接收时间回退”，而不是在这里编一个 now。
     */
    private fun findSignalTime(root: JSONObject, signalMap: JSONObject): Long? {
        val containers = listOfNotNull(
            signalMap,
            root.optJSONObject("data"),
            root,
        )
        val timeKeys = setOf(
            "timestamp",
            "collecttime",
            "collectiontime",
            "updatetime",
            "reporttime",
            "snapshottime",
            "capturetime",
            "lastupdatetime",
            "statustime",
            "datatime",
        )
        for (container in containers) {
            val keys = container.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.lowercase() !in timeKeys) continue
                epochMillis(container.opt(key))?.let { return it }
            }
        }
        return null
    }

    private fun epochMillis(value: Any?): Long? {
        val raw = when (value) {
            is Number -> value.toLong()
            is String -> value.trim().toDoubleOrNull()?.toLong()
            else -> null
        } ?: return null
        val ms = when {
            raw in 1_000_000_000L..99_999_999_999L -> raw * 1000L
            raw in 100_000_000_000L..9_999_999_999_999L -> raw
            else -> return null
        }
        // 2000-01-01 到 2100-01-01：超出这个区间的“时间”不是可用快照时间。
        return ms.takeIf { it in 946_684_800_000L..4_102_444_800_000L }
    }

    private fun JSONObject.toSignalMap(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val keys = keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out[key] = opt(key)?.toString() ?: "null"
        }
        return out
    }

    /** 下发控车指令，返回服务端 msgID（可能为空字符串）。 */
    fun sendControl(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
        command: ControlCommand,
        opPassword: String,
    ): String {
        // 服务端把 oppwd 当作必填项：缺了直接回 result=1「请求参数为空或不合法！」，
        // 不会真的下发给车端，所以在本地就拦下来给一句能看懂的话。
        if (opPassword.isBlank()) throw ApiException("需要操作密码才能控车，请先设置", stage = "control")
        val encToken = gateway.accessToken.ifBlank { old.token }
        val params = linkedMapOf(
            "cmdid" to command.id,
            "state" to command.state,
            "carvin" to vin,
            "oppwd" to Crypto.encryptOperationPassword(opPassword, encToken),
        )
        val signed = core.oldSignedParams(old = old, deviceId = deviceId, params = params)
        val headers = core.controlHeaders(old, gateway, deviceId, vin, carType, signed)
        val form = signed.entries.joinToString("&") { (k, v) -> urlEncode(k) + "=" + urlEncode(v) }
        val regionUrl = MilanEndpoints.requireBaseUrl(appRegion, stage = "control")
        val urls = listOf(
            ProtocolConfig.OLD_BUSINESS_HOST + ProtocolConfig.CONTROL_PATH,
            regionUrl + ProtocolConfig.CONTROL_PATH,
        ).distinct()
        // 控车 POST 不是幂等操作：只有"连接都没建立"时才换主机重试一次，
        // 业务错误、读超时都可能已经下发到车端，必须原样抛出，绝不重发。
        var last: ApiException? = null
        for ((index, url) in urls.withIndex()) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .post(form.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType()))
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .build()
                val json = core.parseJson(core.execute("control", request, control = true), "control")
                val code = core.businessResult(json)
                if (code != null && code !in setOf("0", "200")) {
                    throw ApiException(
                        "${command.label}失败($code): ${json.optString("msg").ifEmpty { json.optString("message") }}",
                        stage = "control",
                        businessCode = code,
                    )
                }
                return extractMsgId(json)
            } catch (e: ApiException) {
                last = e
                if (!e.notDelivered || index == urls.lastIndex) throw e
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ApiException(e.message ?: "控车请求发送失败", stage = "control")
            }
        }
        throw (last ?: ApiException("控车请求发送失败，请检查网络", stage = "control"))
    }

    /**
     * 查询控车结果。
     *
     * 判定依据来自 leapauto：响应顶层 `result == "0"` 表示车辆已执行；
     * 执行后的具体状态文案取顶层 `state`，回退 `status`。
     * 未确认时 confirmed=false，调用方继续轮询。
     */
    fun queryControlResult(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
        msgId: String,
    ): RemoteControlResult? {
        if (msgId.isBlank()) return null
        val signed = core.oldSignedParams(old, deviceId, mapOf("msgID" to msgId))
        val headers = core.controlHeaders(old, gateway, deviceId, vin, carType, signed)
        val regionUrl = MilanEndpoints.requireBaseUrl(appRegion, stage = "control_query")
        val urls = listOf(
            ProtocolConfig.OLD_BUSINESS_HOST + ProtocolConfig.CONTROL_QUERY_PATH,
            regionUrl + ProtocolConfig.CONTROL_QUERY_PATH,
        ).distinct()
        var last: Exception? = null
        for (url in urls) {
            try {
                val builder = url.toHttpUrl().newBuilder()
                signed.forEach { (k, v) -> builder.addQueryParameter(k, v) }
                val request = Request.Builder()
                    .url(builder.build())
                    .get()
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .build()
                val json = core.parseJson(core.execute("control_query", request, control = true), "control_query")
                val data = json.optJSONObject("data")
                val resultCode = json.optString("result").ifEmpty { data?.optString("result").orEmpty() }
                val state = json.optString("state")
                    .ifEmpty { json.optString("status") }
                    .ifEmpty { data?.optString("state").orEmpty() }
                    .ifEmpty { data?.optString("status").orEmpty() }
                return RemoteControlResult(confirmed = resultCode == "0", state = state)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        last?.let { throw it }
        return null
    }

    private fun extractMsgId(json: JSONObject): String {
        findObject(json) { it.has("msgID") || it.has("msgId") || it.has("eventId") }?.let { node ->
            return node.optString("msgID").ifEmpty { node.optString("msgId") }.ifEmpty { node.optString("eventId") }
        }
        val data = json.opt("data")
        return if (data is String) data else ""
    }
}
