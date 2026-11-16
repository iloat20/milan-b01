package probe

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class ProbeEnvelope(
    val code: Int? = null,
    val result: Int? = null,
    val message: String? = null,
    val data: JsonElement? = null,
)

class AuthProbe(
    private val baseUrl: String = Protocol.APP_USER_HOST,
    private val appVersion: String = LocalProtocolConfig.appVersion,
    private val encryptPhone: (String) -> String = {
        PhoneCipher.encrypt(it, LocalProtocolConfig.rsaPublicKey)
    },
    private val client: OkHttpClient = OkHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    fun sendSms(phone: String, deviceId: String): ProbeEnvelope {
        val url = "$baseUrl${Protocol.SMS_PATH}".toHttpUrl().newBuilder()
            .addQueryParameter("phoneNo", encryptPhone(phone))
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .headers(Protocol.appUserHeaders(deviceId, appVersion).toHeaders())
            .build()
        return execute(request)
    }

    fun login(
        phoneCipher: String,
        smsCode: String,
        deviceId: String,
        smDeviceId: String,
    ): ProbeEnvelope {
        val url = "$baseUrl${Protocol.LOGIN_PATH}".toHttpUrl().newBuilder()
            .addQueryParameter("phoneNoCiphertext", phoneCipher)
            .addQueryParameter("smsCode", smsCode)
            .addQueryParameter("deviceID", deviceId)
            .addQueryParameter("smDeviceId", smDeviceId)
            .addQueryParameter("os", "android")
            .addQueryParameter("pageUrl", "")
            .build()
        val request = Request.Builder()
            .url(url)
            .post("".toRequestBody(null))
            .headers(Protocol.appUserHeaders(deviceId, appVersion).toHeaders())
            .build()
        return execute(request)
    }

    private fun execute(request: Request): ProbeEnvelope {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) {
                error("HTTP ${response.code}: empty body")
            }
            val envelope = json.decodeFromString<ProbeEnvelope>(body)
            return envelope.copy(message = envelope.message ?: "HTTP ${response.code}")
        }
    }
}
