package com.milan.b01.protocol

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * AuthApi 的公共管道：传输、网关/旧链路签名、业务码判定、响应解析与错误文案。
 *
 * 按 endpoint 拆出的几个 Api 共用这一份，避免把签名与重试逻辑复制成多份；
 * 这里只做"发请求、判业务码、给错误话术"，不承载任何 endpoint 语义。
 */
internal class AuthCore(
    private val transport: HttpTransport,
    private val controlTransport: HttpTransport,
    private val appVersion: String,
    private val subVersion: String,
) {

    /** 网关签名头：sortAndConcat 后 HMAC-SHA256（登录态）或 SHA-256（换取 token）。 */
    fun gatewayHeaders(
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
        val headers = linkedMapOf<String, String>()
        headers.putAll(STATIC_GATEWAY_HEADERS)
        headers["version"] = appVersion
        headers["nonce"] = nonce
        headers["timestamp"] = timestamp
        headers["deviceId"] = deviceId
        headers["userId"] = userId
        headers["carvin"] = vin
        headers["cartype"] = carType
        headers["x-subversion"] = subVersion
        val signBase = sortAndConcat(
            fixed = mapOf(
                "acceptLanguage" to "zh-CN",
                "channel" to "1",
                "deviceId" to deviceId,
                "deviceType" to "android",
                "nonce" to nonce,
                "source" to "leapmotor",
                "timestamp" to timestamp,
                "version" to appVersion,
            ),
            params = params,
        )
        if (accessToken != null) {
            headers["token"] = accessToken
            val key = signKey ?: throw ApiException("缺少网关签名密钥", stage = "gateway_sign")
            headers["sign"] = Crypto.hmacSha256Hex(key, signBase)
        } else {
            headers["sign"] = Crypto.sha256Hex(signBase)
        }
        return headers
    }

    private fun sortAndConcat(fixed: Map<String, String>, params: Map<String, String?>): String {
        // 口径必须与旧实现一致：固定字段先铺底，同名参数由 params 覆盖，每个 key 只参与一次拼接。
        // 旧链路 oldSignedParams 也带 `nonce`，网关请求头里也有 `nonce`；旧实现是 params 覆盖 fixed，
        // 0.4.73 的"预排序 + fixed 优先"把两者都改坏了：既用了网关头 nonce，又把 nonce 拼了两次，
        // 网关 sign 因而失配（服务端回 result=39），日志里只看到回退主机的 404。
        val keys = (SIGN_FIXED_KEYS + params.keys).distinct().sorted()
        return keys.joinToString("") { key -> params[key] ?: fixed[key] ?: "" }
    }

    fun controlHeaders(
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
    fun oldSignedParams(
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

    /** 旧链路签名 GET：签名参数即查询参数，请求头带旧 App 头 + 网关签名头。 */
    suspend fun oldGetJson(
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
        val json = parseJson(execute(stage, request), stage)
        // 业务码不成功就别把空壳当数据往下传，否则界面表现为"没有数据"。
        if (businessResult(json) !in setOf(null, "0", "200")) {
            throw businessError("读取能耗数据", json, stage)
        }
        return json
    }

    suspend fun execute(stage: String, request: Request, control: Boolean = false): RawResponse = try {
        (if (control) controlTransport else transport).execute(request)
    } catch (e: kotlinx.coroutines.CancellationException) {
        // 协程取消不是“网络失败”：不能包成 ApiException 让上层继续换主机/重试。
        throw e
    } catch (e: Exception) {
        // DNS 解析失败 / 连接被拒绝 / 建连超时：请求必然没到服务端，可以安全地换主机再试。
        // 读超时（`SocketTimeoutException` 但不含 connect 语义）可能已经送达，不标记，调用方不会重发。
        val notDelivered = e is java.net.UnknownHostException ||
            e is java.net.ConnectException ||
            (e is java.net.SocketTimeoutException && e.message.orEmpty().contains("connect", ignoreCase = true))
        throw ApiException(
            "网络请求失败：${e.javaClass.simpleName}${e.message?.let { " " + it.take(80) }.orEmpty()}",
            stage = stage,
            notDelivered = notDelivered,
        )
    }

    fun parseJson(response: RawResponse, stage: String): JSONObject {
        if (!response.isHttpSuccessful) {
            throw ApiException("请求失败，HTTP ${response.statusCode}", response.statusCode, stage)
        }
        return try {
            JSONObject(response.body)
        } catch (_: Exception) {
            throw ApiException("服务端响应格式异常，请稍后重试", response.statusCode, stage)
        }
    }

    suspend fun postJson(url: String, headers: Map<String, String>, body: JSONObject, stage: String): JSONObject {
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

    fun businessResult(response: JSONObject): String? {
        val key = listOf("result", "code").firstOrNull { response.has(it) && !response.isNull(it) } ?: return null
        return response.scalar(key) ?: "[invalid]"
    }

    fun businessError(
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
        val businessCode = listOf("result", "code")
            .firstNotNullOfOrNull { key -> response.scalar(key) }
        return ApiException(
            "$action 失败($codes): ${detail ?: safeMessage(response)}",
            stage = stage,
            businessCode = businessCode,
        )
    }

    private fun safeMessage(response: JSONObject): String {
        val message = response.string("msg") ?: response.string("message").orEmpty()
        return when {
            "临时管制" in message -> "登录触发安全风控临时管制，请稍后重试"

            "验证码" in message && ("过期" in message || "失效" in message) -> "验证码已失效，请重新获取"

            "验证码" in message && ("错误" in message || "不正确" in message) -> "验证码错误，请检查后重试"

            "频繁" in message -> "请求过于频繁，请稍后重试"

            // 服务端拒绝时保留原始 msg 的前 80 字，否则只能看到“服务端拒绝请求”，
            // 无法区分是签名、参数、权限还是车辆不存在。控制字符先清掉。
            else -> message.filterNot { it.isISOControl() }.take(80).trim()
                .ifBlank { "服务端拒绝请求，请稍后重试" }
        }
    }

    private companion object {
        /** 与单次请求无关的固定网关请求头；每次只补 nonce/timestamp/deviceId/userId/carvin/cartype 等变化字段。 */
        val STATIC_GATEWAY_HEADERS: Map<String, String> = linkedMapOf(
            "source" to "leapmotor",
            "channel" to "1",
            "acceptLanguage" to "zh-CN",
            "x-region" to "CN",
            "x-api-signature-version" to "2.0",
            "X-P12_ENC_ALG" to "1",
            "digest" to "",
            "deviceType" to "android",
        )

        /** 网关签名固定参与字段（键集合不变，预排序，避免每次合并两张 map 再 sorted()）。 */
        val SIGN_FIXED_KEYS: List<String> = listOf(
            "acceptLanguage",
            "channel",
            "deviceId",
            "deviceType",
            "nonce",
            "source",
            "timestamp",
            "version",
        ).sorted()
    }
}

internal fun findObject(value: Any?, predicate: (JSONObject) -> Boolean): JSONObject? = when (value) {
    is JSONObject -> if (predicate(value)) {
        value
    } else {
        value.keys().asSequence().mapNotNull { findObject(value.opt(it), predicate) }.firstOrNull()
    }

    is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { findObject(value.opt(it), predicate) }

    else -> null
}

internal fun JSONObject.string(key: String): String? = (opt(key) as? String)?.takeIf { it.isNotBlank() }

internal fun JSONObject.scalar(key: String): String? {
    val value = opt(key)
    return if (value is String) value else (value as? Number)?.toString()
}

internal fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
