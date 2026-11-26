package com.milan.b01.protocol

/** 手机号短信登录得到的旧链路凭据（旧 token）。 */
data class OldAuth(
    val accountId: String,
    val token: String,
    val refreshToken: String,
    val tokenExpired: String,
    val tokenObtainedAtMs: Long,
)

/** 新网关凭据：accessToken + 由 r2/r3 异或推导出的签名密钥。 */
data class GatewayAuth(
    val accountId: String,
    val accessToken: String,
    val refreshToken: String,
    val signKey: ByteArray,
    val expiresAtMs: Long,
) {
    /**
     * `signKey` 是 ByteArray，data class 默认的 equals 只比较引用，等于永远不等；
     * 之前干脆改写成引用相等，代价是 `copy()` 出来的凭证与原件也不相等。
     * 这里按内容比较，语义恢复正常且不会因为字节数组而误判。
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GatewayAuth) return false
        return accountId == other.accountId &&
            accessToken == other.accessToken &&
            refreshToken == other.refreshToken &&
            expiresAtMs == other.expiresAtMs &&
            signKey.contentEquals(other.signKey)
    }

    override fun hashCode(): Int {
        var result = accountId.hashCode()
        result = 31 * result + accessToken.hashCode()
        result = 31 * result + refreshToken.hashCode()
        result = 31 * result + expiresAtMs.hashCode()
        result = 31 * result + signKey.contentHashCode()
        return result
    }
}

data class GatewaySession(val old: OldAuth, val gateway: GatewayAuth)

/** 登录被风控要求极验验证时抛出的挑战参数。 */
data class GeetestChallenge(
    val captchaId: String,
    val riskType: String,
    val requestId: String,
    val phone: String,
    val smsCode: String,
)

data class GeetestResult(
    val captchaOutput: String,
    val genTime: String,
    val lotNumber: String,
    val passToken: String,
    val requestId: String,
) {
    companion object {
        /** 解析极验 `getValidate()` 的 JSON（captcha_output/gen_time/lot_number/pass_token）。 */
        fun fromValidateJson(json: String, requestId: String): GeetestResult {
            val obj = org.json.JSONObject(json)
            return GeetestResult(
                captchaOutput = obj.optString("captcha_output"),
                genTime = obj.optString("gen_time"),
                lotNumber = obj.optString("lot_number"),
                passToken = obj.optString("pass_token"),
                requestId = requestId,
            )
        }
    }
}

class ApiException(
    message: String,
    val httpStatus: Int? = null,
    val stage: String = "api",
    /** 连接尚未建立就失败（DNS/拒绝连接），可以确定请求没有到达服务端。 */
    val notDelivered: Boolean = false,
    /** 服务端业务码（`result`/`code`），只在服务端明确返回非成功码时填写。 */
    val businessCode: String? = null,
) : Exception(message)

class GeetestChallengeRequiredException(val challenge: GeetestChallenge) :
    Exception("登录需要完成极验安全验证")

class DeviceFingerprintException(message: String) : Exception(message)

/** 控车结果查询的解析结果：confirmed=服务端 result==0（车辆已执行）。 */
data class RemoteControlResult(val confirmed: Boolean, val state: String)
