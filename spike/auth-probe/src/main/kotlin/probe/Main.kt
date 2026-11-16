package probe

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

@Serializable
data class ProbeSession(
    val oldToken: String,
    val refreshToken: String,
    val accountId: String,
    val deviceId: String,
    val smDeviceId: String,
)

internal val probeJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    isLenient = true
}

fun main() {
    val dir = Paths.get(".")
    val identity = DeviceIdentity.loadOrCreate(dir)
    val sessionFile = dir.resolve(".probe-session.json")
    loginFlow(identity, sessionFile)
    println("下一步：Task 4 运行网关交换与车辆列表探针。")
}

private fun loginFlow(identity: ProbeIdentity, sessionFile: Path): ProbeSession {
    print("手机号: ")
    val phone = readLine()?.trim().orEmpty()
    require(phone.matches(Regex("^1\\d{10}$"))) { "手机号格式不正确" }

    val probe = AuthProbe()
    val sms = probe.sendSms(phone, identity.deviceId)
    println("发送验证码: code=${sms.code} result=${sms.result} message=${sms.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(sms.data ?: JsonNull)))

    print("短信验证码: ")
    val code = readLine()?.trim().orEmpty()
    require(code.matches(Regex("^\\d{4,8}$"))) { "验证码格式不正确" }

    val phoneCipher = PhoneCipher.encrypt(phone, LocalProtocolConfig.rsaPublicKey)
    val login = probe.login(phoneCipher, code, identity.deviceId, identity.smDeviceId)
    println("登录: code=${login.code} result=${login.result} message=${login.message}")
    println("响应字段（值已脱敏）:")
    println(probeJson.encodeToString(JsonElement.serializer(), redact(login.data ?: JsonNull)))

    val token = extractString(login.data, "token", "accessToken", "access_token")
    if (token == null) {
        System.err.println("登录响应没有 token；根据上方字段名调整提取键后重试，禁止继续。")
        kotlin.system.exitProcess(2)
    }

    val session = ProbeSession(
        oldToken = token,
        refreshToken = extractString(login.data, "refreshToken", "refresh_token").orEmpty(),
        accountId = extractString(login.data, "accountId", "account_id", "userId", "uid").orEmpty(),
        deviceId = identity.deviceId,
        smDeviceId = identity.smDeviceId,
    )
    Files.writeString(sessionFile, probeJson.encodeToString(session))
    println("旧 Token 已保存到 .probe-session.json（gitignore，不打印）。")
    return session
}

internal fun extractString(data: JsonElement?, vararg keys: String): String? {
    if (data is JsonPrimitive) return data.contentOrNull
    val obj = data as? JsonObject ?: return null
    return keys.firstNotNullOfOrNull { key ->
        (obj[key] as? JsonPrimitive)?.contentOrNull
    }
}
