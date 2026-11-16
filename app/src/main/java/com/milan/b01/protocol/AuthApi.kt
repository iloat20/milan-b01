package com.milan.b01.protocol

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 零跑 App 登录链路：短信验证码 → 旧 token → 新网关 accessToken/signKey。
 *
 * 阻塞式，必须在后台线程调用。协议细节见 docs/superpowers/specs 与本文件注释。
 */
class AuthApi(
    private val transport: HttpTransport = HttpTransport(),
    appVersion: String = ProtocolConfig.appVersion,
    private val rsaPublicKey: String = ProtocolConfig.rsaPublicKey,
    private val subVersion: String = "3.24.5-1",
) {
    private val appVersion: String = appVersion

    // ------------------------------------------------------------ 旧链路

    fun sendSms(phone: String, deviceId: String): JSONObject {
        val url = (ProtocolConfig.APP_USER_HOST + ProtocolConfig.SMS_PATH).toHttpUrl().newBuilder()
            .addQueryParameter("phoneNo", Crypto.rsaEncryptPhone(phone, rsaPublicKey))
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .apply { ProtocolConfig.appUserHeaders(deviceId).forEach { (k, v) -> header(k, v) } }
            .build()
        val response = execute(ProtocolConfig.SMS_PATH, request)
        val json = parseJson(response, "send_sms")
        val result = businessResult(json)
        if (result !in setOf("0", "200")) throw businessError("发送验证码", json, "send_sms")
        return json
    }

    /**
     * 短信验证码登录。
     *
     * @throws GeetestChallengeRequiredException 服务端要求极验验证时
     */
    fun login(
        phone: String,
        smsCode: String,
        deviceId: String,
        smDeviceId: String,
        captcha: GeetestResult? = null,
    ): OldAuth {
        if (smDeviceId.isBlank()) throw DeviceFingerprintException("设备安全组件未返回有效标识")
        val params = linkedMapOf(
            "phoneNoCiphertext" to Crypto.rsaEncryptPhone(phone, rsaPublicKey),
            "smsCode" to smsCode.trim(),
            "deviceID" to deviceId,
            "smDeviceId" to smDeviceId,
            "os" to "android",
            "pageUrl" to "",
        )
        if (captcha != null) {
            val blank = captcha.captchaOutput.isBlank() || captcha.genTime.isBlank() ||
                captcha.lotNumber.isBlank() || captcha.passToken.isBlank() || captcha.requestId.isBlank()
            if (blank) throw ApiException("安全验证凭据不完整，请重新验证后重试", stage = "login")
            params["captchaOutput"] = captcha.captchaOutput
            params["genTime"] = captcha.genTime
            params["lotNumber"] = captcha.lotNumber
            params["passToken"] = captcha.passToken
            params["requestId"] = captcha.requestId
            params["phone"] = phone.trim()
        }
        val url = (ProtocolConfig.APP_USER_HOST + ProtocolConfig.LOGIN_PATH).toHttpUrl().newBuilder()
            .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        val request = Request.Builder()
            .url(url)
            .post("".toRequestBody(null))
            .apply { ProtocolConfig.appUserHeaders(deviceId).forEach { (k, v) -> header(k, v) } }
            .build()
        val json = parseJson(execute(ProtocolConfig.LOGIN_PATH, request), "login")
        return parseLoginResponse(json, phone, smsCode)
    }

    private fun parseLoginResponse(response: JSONObject, phone: String, smsCode: String): OldAuth {
        val data = response.optJSONObject("data")
        val auth = data?.optJSONObject("appLoginVO")
            ?: data?.optJSONObject("appOneLoginVO")
            ?: findObject(response) { it.has("accountId") && it.has("token") }
        val result = businessResult(response)
        val accountId = auth?.scalar("accountId")?.takeIf { it.isNotBlank() }
        val token = auth?.string("token")
        if (accountId != null && token != null && (result == null || result in setOf("0", "200"))) {
            return OldAuth(
                accountId = accountId,
                token = token,
                refreshToken = auth.string("refreshToken").orEmpty(),
                tokenExpired = auth.scalar("tokenExpired").orEmpty(),
                tokenObtainedAtMs = System.currentTimeMillis(),
            )
        }
        val riskType = data?.string("risk_type") ?: response.string("risk_type")
        if (riskType != null) {
            val requestId = data?.string("requestId") ?: response.string("requestId")
                ?: throw businessError("登录", response, "login", "安全验证挑战缺少 requestId")
            val captchaId = riskType.split('|').firstOrNull { it.matches(Regex("[0-9a-fA-F]{32}")) }
                ?: ProtocolConfig.SMS_CAPTCHA_ID
            throw GeetestChallengeRequiredException(
                GeetestChallenge(captchaId, riskType, requestId, phone.trim(), smsCode.trim()),
            )
        }
        throw businessError("登录", response, "login")
    }

    // ------------------------------------------------------------ 新网关

    /** 用旧 token 换取新网关 accessToken/signKey。 */
    fun exchangeGateway(old: OldAuth, deviceId: String): GatewayAuth {
        val body = JSONObject().apply {
            put("identifier", old.accountId)
            put("identifierType", "1")
            put("security", old.token)
        }
        val signParams = mapOf(
            "identifier" to old.accountId,
            "identifierType" to "1",
            "security" to old.token,
        )
        val headers = gatewayHeaders(
            params = signParams,
            deviceId = deviceId,
            userId = old.accountId,
            accessToken = null,
            signKey = null,
        )
        val json = postJson(ProtocolConfig.GLOBAL_HOST + ProtocolConfig.GATEWAY_LOGIN_PATH, headers, body, "gateway_login")
        return extractGatewayAuth(json, old)
    }

    /** 网关 token 续期。 */
    fun refreshGateway(old: OldAuth, gateway: GatewayAuth, deviceId: String): GatewayAuth {
        if (gateway.refreshToken.isBlank()) throw ApiException("缺少 refreshToken，无法自动续期", stage = "gateway_refresh")
        val body = JSONObject().apply { put("refreshToken", gateway.refreshToken) }
        val headers = gatewayHeaders(
            params = mapOf("refreshToken" to gateway.refreshToken),
            deviceId = deviceId,
            userId = old.accountId,
            accessToken = gateway.accessToken,
            signKey = gateway.signKey,
        )
        val json = postJson(ProtocolConfig.GLOBAL_HOST + ProtocolConfig.GATEWAY_REFRESH_PATH, headers, body, "gateway_refresh")
        return extractGatewayAuth(json, old)
    }

    /** 车辆列表（网关链路）。 */
    fun listVehicles(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String = "",
        carType: String = "",
    ): JSONObject {
        val headers = gatewayHeaders(
            params = emptyMap(),
            deviceId = deviceId,
            userId = old.accountId,
            accessToken = gateway.accessToken,
            signKey = gateway.signKey,
            vin = vin,
            carType = carType,
        )
        val request = Request.Builder()
            .url(ProtocolConfig.GLOBAL_HOST + ProtocolConfig.VEHICLE_LIST_PATH)
            .get()
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val response = execute("vehicle_list", request)
        val json = parseJson(response, "vehicle_list")
        if (businessResult(json) !in setOf(null, "0", "200")) throw businessError("获取车辆列表", json, "vehicle_list")
        return json
    }

    private fun extractGatewayAuth(json: JSONObject, old: OldAuth): GatewayAuth {
        val data = json.optJSONObject("data")
            ?: findObject(json) { it.has("accessToken") && it.optJSONObject("signParam") != null }
            ?: throw ApiException("网关登录响应缺少 accessToken/signParam", stage = "gateway_login")
        val accessToken = data.optString("accessToken")
        val signParam = data.optJSONObject("signParam")
        val r2 = signParam?.optString("r2").orEmpty()
        val r3 = signParam?.optString("r3").orEmpty()
        if (accessToken.isEmpty() || r2.isEmpty() || r3.isEmpty()) {
            throw ApiException("网关登录响应缺少 signParam.r2/r3", stage = "gateway_login")
        }
        val signKey = Crypto.deriveSignKey(accessToken, r2, r3)
        val expiresAt = Crypto.jwtExpiryMs(accessToken).takeIf { it > 0 } ?: 0L
        return GatewayAuth(
            // 网关 HMAC 契约继续使用旧链路 accountId。
            accountId = old.accountId,
            accessToken = accessToken,
            refreshToken = data.optString("refreshToken", ""),
            signKey = signKey,
            expiresAtMs = expiresAt,
        )
    }

    /** 网关签名头：sortAndConcat 后 HMAC-SHA256（登录态）或 SHA-256（换取 token）。 */
    private fun gatewayHeaders(
        params: Map<String, String?>,
        deviceId: String,
        userId: String,
        accessToken: String?,
        signKey: ByteArray?,
        vin: String = "",
        carType: String = "",
    ): Map<String, String> {
        val nonce = Crypto.randomNonce()
        val timestamp = System.currentTimeMillis().toString()
        val headers = linkedMapOf<String, String>(
            "source" to "leapmotor",
            "channel" to "1",
            "acceptLanguage" to "zh-CN",
            "x-region" to "CN",
            "x-api-signature-version" to "2.0",
            "digest" to "",
            "version" to appVersion,
            "deviceType" to "android",
            "nonce" to nonce,
            "timestamp" to timestamp,
            "deviceId" to deviceId,
            "userId" to userId,
            "carvin" to vin,
            "cartype" to carType,
            "x-subversion" to subVersion,
        )
        val signHeaders = mapOf(
            "acceptLanguage" to "zh-CN",
            "channel" to "1",
            "deviceId" to deviceId,
            "deviceType" to "android",
            "nonce" to nonce,
            "source" to "leapmotor",
            "timestamp" to timestamp,
            "version" to appVersion,
        )
        val signBase = sortAndConcat(signHeaders, params)
        if (accessToken != null) {
            headers["token"] = accessToken
            val key = signKey ?: throw ApiException("缺少网关签名密钥", stage = "gateway_sign")
            headers["sign"] = Crypto.hmacSha256Hex(key, signBase)
        } else {
            headers["sign"] = Crypto.sha256Hex(signBase)
        }
        return headers
    }

    private fun sortAndConcat(vararg maps: Map<String, String?>): String {
        val merged = LinkedHashMap<String, String>()
        for (map in maps) for ((k, v) in map) if (v != null) merged[k] = v
        return merged.keys.sorted().joinToString("") { merged[it]!! }
    }


    // ------------------------------------------------------------ 车辆与车况

    data class RouteInfo(val appRegion: String, val appCenter: String)

    /** 车辆所属区域路由；车况接口跑在 appRegion 这个主机下。 */
    fun getCarRoute(old: OldAuth, gateway: GatewayAuth, deviceId: String, vin: String, carType: String): RouteInfo {
        val params = mapOf("vin" to vin)
        val headers = gatewayHeaders(params, deviceId, old.accountId, gateway.accessToken, gateway.signKey, vin, carType)
        val url = (ProtocolConfig.GLOBAL_HOST + ProtocolConfig.ROUTE_PATH).toHttpUrl().newBuilder()
            .addQueryParameter("vin", vin)
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val json = parseJson(execute("route", request), "route")
        if (businessResult(json) !in setOf(null, "0", "200")) throw businessError("获取车辆路由", json, "route")
        val data = json.optJSONObject("data")
        val region = data?.optString("appRegion").orEmpty()
        if (region.isBlank()) throw ApiException("车辆路由响应缺少 appRegion", stage = "route")
        return RouteInfo(region.trimEnd('/'), data?.optString("appCenter").orEmpty())
    }

    /** 车况查询：返回命名字段后的信号表。 */
    fun querySignals(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
    ): Map<String, String> {
        val params = mapOf("vin" to vin)
        val headers = gatewayHeaders(params, deviceId, old.accountId, gateway.accessToken, gateway.signKey, vin, carType)
        val body = JSONObject().apply { put("vin", vin) }
        val request = Request.Builder()
            .url(appRegion.trimEnd('/') + ProtocolConfig.STATUS_PATH)
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val json = parseJson(execute("vehicle_status", request), "vehicle_status")
        if (businessResult(json) !in setOf(null, "0", "200")) {
            throw businessError("获取车况", json, "vehicle_status")
        }
        val signalMap = findSignalMap(json)
            ?: throw ApiException("车况接口未返回 signalMap", stage = "vehicle_status")
        return signalMap
    }

    /** 车况原始响应里 signalMap 的位置随车型变化，按结构嗅探。 */
    private fun findSignalMap(value: Any?): Map<String, String>? {
        val direct = when (value) {
            is JSONObject -> value.optJSONObject("signalMap") ?: value.optJSONObject("data")?.optJSONObject("signalMap")
            else -> null
        }
        direct?.let { return it.toSignalMap() }
        val numeric = findObject(value) { candidate ->
            val keys = candidate.keys().asSequence().toList()
            keys.isNotEmpty() && keys.count { it.all(Char::isDigit) } * 2 >= keys.size
        }
        return numeric?.toSignalMap()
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


    // ------------------------------------------------------------ 控车

    /** 下发控车指令，返回服务端 msgID（可能为空字符串）。 */
    fun sendControl(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
        command: ControlCommand,
        opPassword: String = "",
    ): String {
        val encToken = gateway.accessToken.ifBlank { old.token }
        val params = linkedMapOf(
            "cmdid" to command.id,
            "state" to command.state,
            "carvin" to vin,
        )
        // 账号未设置操作密码时不下发 oppwd（服务端按无密码账号处理）。
        if (opPassword.isNotBlank()) {
            params["oppwd"] = Crypto.encryptOperationPassword(opPassword, encToken)
        }
        val signed = oldSignedParams(old = old, deviceId = deviceId, params = params)
        val headers = controlHeaders(old, gateway, deviceId, vin, carType, signed)
        val form = signed.entries.joinToString("&") { (k, v) -> urlEncode(k) + "=" + urlEncode(v) }
        val urls = listOf(
            ProtocolConfig.OLD_BUSINESS_HOST + ProtocolConfig.CONTROL_PATH,
            appRegion.trimEnd('/') + ProtocolConfig.CONTROL_PATH,
        ).distinct()
        var last: Exception? = null
        for (url in urls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .post(form.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType()))
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .build()
                val json = parseJson(execute("control", request), "control")
                val code = businessResult(json)
                if (code != null && code !in setOf("0", "200")) {
                    throw ApiException(
                        "${command.label}失败($code): ${json.optString("msg").ifEmpty { json.optString("message") }}",
                        stage = "control",
                    )
                }
                return extractMsgId(json)
            } catch (e: Exception) {
                last = e
            }
        }
        throw (last as? ApiException ?: ApiException("控车请求发送失败，请检查网络", stage = "control"))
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
        val signed = oldSignedParams(old, deviceId, mapOf("msgID" to msgId))
        val headers = controlHeaders(old, gateway, deviceId, vin, carType, signed)
        val urls = listOf(
            ProtocolConfig.OLD_BUSINESS_HOST + ProtocolConfig.CONTROL_QUERY_PATH,
            appRegion.trimEnd('/') + ProtocolConfig.CONTROL_QUERY_PATH,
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
                val json = parseJson(execute("control_query", request), "control_query")
                val data = json.optJSONObject("data")
                val resultCode = json.optString("result").ifEmpty { data?.optString("result").orEmpty() }
                val state = json.optString("state")
                    .ifEmpty { json.optString("status") }
                    .ifEmpty { data?.optString("state").orEmpty() }
                    .ifEmpty { data?.optString("status").orEmpty() }
                return RemoteControlResult(confirmed = resultCode == "0", state = state)
            } catch (e: Exception) {
                last = e
            }
        }
        last?.let { throw it }
        return null
    }

    /**
     * 里程能耗明细：累计能耗、总里程与能耗趋势。
     *
     * 业务参数用 `vin`（服务端按此名校验，换成 carvin 会被拒）。
     */
    fun energyDetail(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTime: Long? = null,
        endTime: Long? = null,
    ): JSONObject {
        // 服务端对参数组合与主机都敏感：先按"仅 vin + timespan"（官方 v1.22 抓包格式），
        // 再退化成带时间范围的写法，每个组合都在两台候选主机上试一遍。
        val hosts = listOf(ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.GLOBAL_HOST).distinct()
        val variants = buildList {
            add(linkedMapOf("vin" to vin))
            if (beginTime != null && endTime != null) {
                add(
                    linkedMapOf(
                        "vin" to vin,
                        "begintime" to beginTime.toString(),
                        "endtime" to endTime.toString(),
                    ),
                )
            }
        }
        var last: Exception? = null
        for (params in variants) {
            for (host in hosts) {
                try {
                    return oldGetJson(
                        host, ProtocolConfig.ENERGY_DETAIL_PATH, params,
                        old, gateway, deviceId, vin, carType, "energy_detail",
                    )
                } catch (e: Exception) {
                    last = e
                }
            }
        }
        throw last ?: ApiException("能耗接口请求失败", stage = "energy_detail")
    }

    /** 区间能耗构成（行车/空调/其他）。该接口的业务参数名是 `carvin`。 */
    fun lastWeekEnergy(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTime: Long,
        endTime: Long,
    ): JSONObject {
        val params = linkedMapOf(
            "begintime" to beginTime.toString(),
            "endtime" to endTime.toString(),
            "carvin" to vin,
        )
        return oldGetJson(
            ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.LAST_WEEK_ENERGY_PATH, params,
            old, gateway, deviceId, vin, carType, "energy_composition",
        )
    }

    /** 近 N 周百公里能耗排行。同为 `carvin` 业务参数。 */
    fun weeklyRank(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
    ): JSONObject = oldGetJson(
        ProtocolConfig.DRIVING_RECORD_HOST,
        ProtocolConfig.WEEKLY_RANK_PATH,
        linkedMapOf("carvin" to vin),
        old, gateway, deviceId, vin, carType, "energy_rank",
    )

    /** 旧链路签名 GET：签名参数即查询参数，请求头带旧 App 头 + 网关签名头。 */
    private fun oldGetJson(
        host: String,
        path: String,
        params: Map<String, String>,
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        stage: String,
    ): JSONObject {
        val signed = oldSignedParams(old, deviceId, params)
        val headers = controlHeaders(old, gateway, deviceId, vin, carType, signed)
        val builder = (host + path).toHttpUrl().newBuilder()
        signed.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        val request = Request.Builder()
            .url(builder.build())
            .get()
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        return parseJson(execute(stage, request), stage)
    }

    private fun controlHeaders(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        signed: Map<String, String>,
    ): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers.putAll(ProtocolConfig.appUserHeaders(deviceId, old.token))
        headers.putAll(gatewayHeaders(signed, deviceId, old.accountId, gateway.accessToken, gateway.signKey, vin, carType))
        return headers
    }

    /**
     * 旧链路签名参数：timespan/nonce/deviceID/token + 业务参数参与 md5Short 签名，
     * 签名后剔除 token 并追加 signStr。
     */
    private fun oldSignedParams(
        old: OldAuth,
        deviceId: String,
        params: Map<String, String>,
    ): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        map["timespan"] = System.currentTimeMillis().toString()
        map["nonce"] = Crypto.randomNonce()
        map["deviceID"] = deviceId
        map["token"] = old.token
        map.putAll(params)
        val signStr = Crypto.md5Short(map.keys.sorted().joinToString("") { map[it].orEmpty() })
        map.remove("token")
        map["signStr"] = signStr
        return map
    }


    private fun extractMsgId(json: JSONObject): String {
        findObject(json) { it.has("msgID") || it.has("msgId") || it.has("eventId") }?.let { node ->
            return node.optString("msgID").ifEmpty { node.optString("msgId") }.ifEmpty { node.optString("eventId") }
        }
        val data = json.opt("data")
        return if (data is String) data else ""
    }

    // ------------------------------------------------------------ 工具

    private fun execute(stage: String, request: Request): RawResponse = try {
        transport.execute(request)
    } catch (e: Exception) {
        // 把真实异常类型带出来，方便在真机上定位（TLS / DNS / 超时区别很大）。
        throw ApiException(
            "网络请求失败：${e.javaClass.simpleName}${e.message?.let { " " + it.take(80) }.orEmpty()}",
            stage = stage,
        )
    }

    private fun parseJson(response: RawResponse, stage: String): JSONObject {
        if (!response.isHttpSuccessful) {
            throw ApiException("请求失败，HTTP ${response.statusCode}", response.statusCode, stage)
        }
        return try {
            JSONObject(response.body)
        } catch (_: Exception) {
            throw ApiException("服务端响应格式异常，请稍后重试", response.statusCode, stage)
        }
    }

    private fun postJson(url: String, headers: Map<String, String>, body: JSONObject, stage: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val response = execute(stage, request)
        val json = parseJson(response, stage)
        val result = businessResult(json)
        if (result !in setOf(null, "0", "200")) throw businessError(stage, json, stage)
        return json
    }

    private fun businessResult(response: JSONObject): String? {
        val key = listOf("result", "code").firstOrNull { response.has(it) && !response.isNull(it) } ?: return null
        return response.scalar(key) ?: "[invalid]"
    }

    private fun businessError(
        action: String,
        response: JSONObject,
        stage: String,
        detail: String? = null,
    ): ApiException {
        val codes = listOf("result", "code").mapNotNull { key ->
            response.scalar(key)?.let { value ->
                "$key=${value.takeIf { it.matches(Regex("-?[0-9]{1,9}")) } ?: "[已隐藏]"}"
            }
        }.joinToString(", ").ifEmpty { "无业务码" }
        return ApiException("$action 失败($codes): ${detail ?: safeMessage(response)}", stage = stage)
    }

    private fun safeMessage(response: JSONObject): String {
        val message = response.string("msg") ?: response.string("message").orEmpty()
        return when {
            "临时管制" in message -> "登录触发安全风控临时管制，请稍后重试"
            "验证码" in message && ("过期" in message || "失效" in message) -> "验证码已失效，请重新获取"
            "验证码" in message && ("错误" in message || "不正确" in message) -> "验证码错误，请检查后重试"
            "频繁" in message -> "请求过于频繁，请稍后重试"
            else -> "服务端拒绝请求，请稍后重试"
        }
    }

    private fun findObject(value: Any?, predicate: (JSONObject) -> Boolean): JSONObject? = when (value) {
        is JSONObject -> if (predicate(value)) value else {
            value.keys().asSequence().mapNotNull { findObject(value.opt(it), predicate) }.firstOrNull()
        }
        is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { findObject(value.opt(it), predicate) }
        else -> null
    }

    private fun JSONObject.string(key: String): String? = (opt(key) as? String)?.takeIf { it.isNotBlank() }

    private fun JSONObject.scalar(key: String): String? = when (val v = opt(key)) {
        is String -> v
        is Number -> v.toString()
        else -> null
    }

    @Suppress("unused")
    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
