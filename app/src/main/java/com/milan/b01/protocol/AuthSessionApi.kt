package com.milan.b01.protocol

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 登录与网关：短信验证码 → 旧 token → 新网关 accessToken/signKey，以及车辆列表。
 *
 * 挂起式：在 IO 上下文调用；协程取消会断开在途 HTTP，而不是等读超时。
 * 协议细节以本类与 [AuthApi] 的注释为准。
 */
internal class AuthSessionApi(
    private val core: AuthCore,
    private val rsaPublicKey: String,
) {

    suspend fun sendSms(phone: String, deviceId: String): JSONObject {
        val url = (ProtocolConfig.APP_USER_HOST + ProtocolConfig.SMS_PATH).toHttpUrl().newBuilder()
            .addQueryParameter("phoneNo", Crypto.rsaEncryptPhone(phone, rsaPublicKey))
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .apply { ProtocolConfig.appUserHeaders(deviceId).forEach { (k, v) -> header(k, v) } }
            .build()
        val response = core.execute(ProtocolConfig.SMS_PATH, request)
        val json = core.parseJson(response, "send_sms")
        val result = core.businessResult(json)
        if (result !in setOf("0", "200")) throw core.businessError("发送验证码", json, "send_sms")
        return json
    }

    /**
     * 短信验证码登录。
     *
     * @throws GeetestChallengeRequiredException 服务端要求极验验证时
     */
    suspend fun login(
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
        val json = core.parseJson(core.execute(ProtocolConfig.LOGIN_PATH, request), "login")
        return parseLoginResponse(json, phone, smsCode)
    }

    private fun parseLoginResponse(response: JSONObject, phone: String, smsCode: String): OldAuth {
        val data = response.optJSONObject("data")
        val auth = data?.optJSONObject("appLoginVO")
            ?: data?.optJSONObject("appOneLoginVO")
            ?: findObject(response) { it.has("accountId") && it.has("token") }
        val result = core.businessResult(response)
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
                ?: throw core.businessError("登录", response, "login", "安全验证挑战缺少 requestId")
            val captchaId = riskType.split('|').firstOrNull { it.matches(Regex("[0-9a-fA-F]{32}")) }
                ?: ProtocolConfig.SMS_CAPTCHA_ID
            throw GeetestChallengeRequiredException(
                GeetestChallenge(captchaId, riskType, requestId, phone.trim(), smsCode.trim()),
            )
        }
        throw core.businessError("登录", response, "login")
    }

    /** 用旧 token 换取新网关 accessToken/signKey。 */
    suspend fun exchangeGateway(old: OldAuth, deviceId: String): GatewayAuth {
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
        val headers = core.gatewayHeaders(
            params = signParams,
            deviceId = deviceId,
            userId = old.accountId,
            accessToken = null,
            signKey = null,
        )
        val json = core.postJson(ProtocolConfig.GLOBAL_HOST + ProtocolConfig.GATEWAY_LOGIN_PATH, headers, body, "gateway_login")
        return extractGatewayAuth(json, old)
    }

    /** 网关 token 续期。 */
    suspend fun refreshGateway(old: OldAuth, gateway: GatewayAuth, deviceId: String): GatewayAuth {
        if (gateway.refreshToken.isBlank()) throw ApiException("缺少 refreshToken，无法自动续期", stage = "gateway_refresh")
        val body = JSONObject().apply { put("refreshToken", gateway.refreshToken) }
        val headers = core.gatewayHeaders(
            params = mapOf("refreshToken" to gateway.refreshToken),
            deviceId = deviceId,
            userId = old.accountId,
            accessToken = gateway.accessToken,
            signKey = gateway.signKey,
        )
        val json = core.postJson(ProtocolConfig.GLOBAL_HOST + ProtocolConfig.GATEWAY_REFRESH_PATH, headers, body, "gateway_refresh")
        return extractGatewayAuth(json, old)
    }

    /** 车辆列表（网关链路）。 */
    suspend fun listVehicles(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String = "",
        carType: String = "",
    ): JSONObject {
        val headers = core.gatewayHeaders(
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
        val response = core.execute("vehicle_list", request)
        val json = core.parseJson(response, "vehicle_list")
        if (core.businessResult(json) !in setOf(null, "0", "200")) throw core.businessError("获取车辆列表", json, "vehicle_list")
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
}
