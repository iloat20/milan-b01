package probe

object Protocol {
    const val APP_USER_HOST = "https://appuser.leapmotor.cn"
    const val GLOBAL_HOST = "https://app-gw-global-master.leapmotor.com"

    const val SMS_PATH = "/app-user/applogin/compliance/sendmessagecode"
    const val LOGIN_PATH = "/app-user/applogin/check_login_with_phone"
    const val GATEWAY_LOGIN_PATH = "/base/base-user/account/v1/login"
    const val VEHICLE_LIST_PATH = "/app/app-global-service/v1/vehicle/list"

    fun appUserHeaders(
        deviceId: String,
        appVersion: String = LocalProtocolConfig.appVersion,
    ): Map<String, String> = mapOf(
        "User-Agent" to "okhttp/4.9.3",
        "APPPlatform" to "Android",
        "APPVersion" to appVersion,
        "APPImei" to deviceId,
        "C-VERSIONS" to "APP",
        "XFX-CDN-VRS" to "v4",
    )
}
