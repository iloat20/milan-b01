package com.milan.b01.protocol

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.URLDecoder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 控车请求体契约：`oppwd` 是服务端必填项，缺了只会拿到 result=1「请求参数为空或不合法！」。
 * 这里锁住"请求里一定带 oppwd 且是正确 AES 密文"。
 */
@RunWith(RobolectricTestRunner::class)
class ControlRequestTest {

    @Test
    fun `unlock sends encrypted op password`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"result":0,"data":"msg-1"}"""))
        server.start()
        try {
            val api = apiPointingAt(server)
            val msgId = api.vehicle.sendControl(
                old = OLD,
                gateway = GATEWAY,
                deviceId = "device-1",
                vin = VIN,
                carType = "B01",
                appRegion = "https://appregion.leapmotor.com",
                command = ControlCommands.byLabel("解锁")!!,
                opPassword = "1234",
            )

            assertEquals("msg-1", msgId)
            val body = server.takeRequest().body.readUtf8()
            val params = body.split("&").filter { it.contains("=") }.associate {
                it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
            assertEquals("110", params["cmdid"])
            assertEquals(VIN, params["carvin"])
            assertEquals("""{"value":"unlock"}""", params["state"])
            assertEquals("1234", decryptOppwd(params.getValue("oppwd"), GATEWAY.accessToken))
            assertFalse("明文密码不能出现在请求体里", body.contains("\"1234\"") || body.contains("=1234"))
        } finally {
            server.shutdown()
        }
    }

    /** 业务拒绝时不能再换主机重发：控车 POST 不是幂等操作。 */
    @Test
    fun `business rejection is not retried on the fallback host`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"result":1,"msg":"请求参数为空或不合法！"}"""))
        server.start()
        try {
            val api = apiPointingAt(server)
            val error = runCatching {
                api.vehicle.sendControl(
                    old = OLD,
                    gateway = GATEWAY,
                    deviceId = "device-1",
                    vin = VIN,
                    carType = "B01",
                    appRegion = "https://appregion.leapmotor.com",
                    command = ControlCommands.byLabel("解锁")!!,
                    opPassword = "1234",
                )
            }.exceptionOrNull()

            assertTrue(error is ApiException)
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `operation password uses lowercase md5 key bytes`() {
        val token = "A".repeat(32) + "B".repeat(32)

        // 官方服务端按小写十六进制字节解密；大写 key/iv 会把正确密码解成乱码。
        assertEquals("GyXYiVJolwuybnlAiAgvVg==", Crypto.encryptOperationPassword("1234", token))
        // 旧链路 signStr 仍保持大写，两者不能合并。
        assertEquals("58E8DADE5256075E", Crypto.md5Short(token.substring(0, 32)))
        assertEquals("58e8dade5256075e", Crypto.md5ShortLower(token.substring(0, 32)))
    }

    @Test
    fun `blank op password fails before hitting network`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val api = apiPointingAt(server)
            val error = runCatching {
                api.vehicle.sendControl(
                    old = OLD,
                    gateway = GATEWAY,
                    deviceId = "device-1",
                    vin = VIN,
                    carType = "B01",
                    appRegion = "https://appregion.leapmotor.com",
                    command = ControlCommands.byLabel("解锁")!!,
                    opPassword = "",
                )
            }.exceptionOrNull()

            assertTrue(error is ApiException)
            assertTrue(error!!.message.orEmpty().contains("操作密码"))
            assertEquals(0, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    /** 把固定主机重定向到本地 MockWebServer，路径保持不变。 */
    private fun apiPointingAt(server: MockWebServer): AuthApi {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                // 保留 path + query；只换 host/port，否则旧链路的 signStr/timespan
                // 会在测试里被静默丢掉，断言看起来通过、实际没测到。
                val pathAndQuery = original.url.encodedPath +
                    (original.url.encodedQuery?.let { "?$it" } ?: "")
                chain.proceed(
                    original.newBuilder().url(server.url(pathAndQuery)).build(),
                )
            }
            .build()
        return AuthApi(transport = HttpTransport(client), appVersion = "4.6.1")
    }

    private fun decryptOppwd(encrypted: String, token: String): String {
        // 服务端按小写十六进制字节解密；用大写 md5Short 会得到不同的 key/iv。
        val key = Crypto.md5ShortLower(token.substring(0, 32)).toByteArray(Charsets.UTF_8)
        val iv = Crypto.md5ShortLower(token.substring(32, 64)).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return String(cipher.doFinal(Base64.getDecoder().decode(encrypted)), Charsets.UTF_8)
    }

    private companion object {
        const val VIN = "LPAB1234567890626"

        val OLD = OldAuth(
            accountId = "1001",
            token = "T".repeat(64),
            refreshToken = "",
            tokenExpired = "",
            tokenObtainedAtMs = 0,
        )

        val GATEWAY = GatewayAuth(
            accountId = "1001",
            accessToken = "A".repeat(64),
            refreshToken = "",
            signKey = ByteArray(32),
            expiresAtMs = 0,
        )
    }
}
