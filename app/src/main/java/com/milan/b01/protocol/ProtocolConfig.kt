package com.milan.b01.protocol

import com.milan.b01.BuildConfig

/**
 * 零跑 App 云接口协议常量。
 *
 * 事实来源：开源项目 stephenwang1011/leapauto（已可正常登录/控车的实现）与零跑官方 App 公开接口。
 * 协议路径、请求头、常量属于接口事实；本文件为 MILAN 自己的实现。
 */
object ProtocolConfig {
    const val APP_USER_HOST = "https://appuser.leapmotor.cn"
    const val GLOBAL_HOST = "https://app-gw-global-master.leapmotor.com"

    const val SMS_PATH = "/app-user/applogin/compliance/sendmessagecode"
    const val LOGIN_PATH = "/app-user/applogin/check_login_with_phone"
    const val GATEWAY_LOGIN_PATH = "/base/base-user/account/v1/login"
    const val GATEWAY_REFRESH_PATH = "/base/base-user/token/v1/refresh"
    const val VEHICLE_LIST_PATH = "/app/app-global-service/v1/vehicle/list"
    const val ROUTE_PATH = "/app/app-global-service/v1/vehicle/getCarRoute"

    /** 控车指令下发与结果查询；主机优先用 appRegion，回退旧业务网关。 */
    const val CONTROL_PATH = "/app/app-control-service/v3/api/appremotectl"
    const val CONTROL_QUERY_PATH = "/app/app-control-service/v3/api/appremotectl/query"
    const val OLD_BUSINESS_HOST = "https://appgateway.leapmotor.com"

    /** 能耗与里程报表；由旧业务网关 appgateway 提供（不在 appRegion 上）。 */
    const val DRIVING_RECORD_HOST = "https://appgateway.leapmotor.com"
    const val ENERGY_DETAIL_PATH = "/carownerservice/v3/api/drivingrecord/mileage/energy/detail"
    const val LAST_WEEK_ENERGY_PATH = "/carownerservice/v3/api/drivingrecord/getLastweekEC"
    const val WEEKLY_RANK_PATH = "/carownerservice/v3/api/drivingrecord/getLastNweeks100kmECAndRank"

    /** 车况查询；主机由 getCarRoute 返回的 appRegion 决定。 */
    const val STATUS_PATH = "/app/app-signal-service/signal/info/query"

    /** 极验验证码默认 captchaId，仅在 risk_type 中解析不到 32 位 id 时使用。 */
    const val SMS_CAPTCHA_ID = "278c775b5dcb8dda2a2f196f60a28a34"

    /** 官方 RSA 公钥（X.509 DER → Base64），用于手机号加密。 */
    const val DEFAULT_RSA_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDHUIQKhkwNqJFTZPe98mC1lmpbY9r/+7PEWZg8ebqYXT3sumKRaQ0zcoTx42x0iybmCRXy4CcZrgGAbwKzwqwNw0rFquJ6c7mgQA6k3lZU3p96qBlzK7DSkoFR6mO9pjcd2hlJ8wH+IwI5b8IWWZhwVN/4cM7npG0S0zeRn3soEwIDAQAB"

    /** 官方 App 版本号（服务端按此值校验 User-Agent 链路）。 */
    const val DEFAULT_APP_VERSION = "4.6.1"

    val appVersion: String
        get() = BuildConfig.PROTOCOL_APP_VERSION.trim().ifEmpty { DEFAULT_APP_VERSION }

    val rsaPublicKey: String
        get() = BuildConfig.PROTOCOL_RSA_PUBLIC_KEY.trim().ifEmpty { DEFAULT_RSA_PUBLIC_KEY }

    fun appUserHeaders(deviceId: String, token: String? = null): Map<String, String> =
        linkedMapOf<String, String>(
            "User-Agent" to "okhttp/4.9.3",
            "APPPlatform" to "Android",
            "APPVersion" to appVersion,
            "APPImei" to deviceId,
            "C-VERSIONS" to "APP",
            "XFX-CDN-VRS" to "v4",
        ).apply {
            if (!token.isNullOrBlank()) this["XFX-CDN-CROSS-NODE"] = token
        }
}
