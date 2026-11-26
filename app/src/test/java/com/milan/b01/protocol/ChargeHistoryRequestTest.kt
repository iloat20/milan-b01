package com.milan.b01.protocol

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

/**
 * 充电历史请求契约：JSON body 带业务字段，分页参数全部参与网关 HMAC。
 *
 * 真机没法在单测里登录，但至少要把“请求长什么样”锁住：
 * 路径、方法、Content-Type、分页字段、timeZone 和 sign 头都不能在后续重构里悄悄变掉。
 */
@RunWith(RobolectricTestRunner::class)
class ChargeHistoryRequestTest {

    @Test
    fun `charge history posts json body signed with gateway hmac`() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """{"result":"0","data":{"total":1,"list":[{"chargeGunStartTs":1700000000000,
                "chargeGunEndTs":1700003600000,"chargeType":"2","chargeInEnergy":12.5}]}}""".trimIndent(),
            ),
        )
        server.start()
        try {
            val api = apiPointingAt(server)
            val response = api.chargeHistory(
                old = OLD,
                gateway = GATEWAY,
                deviceId = "device-1",
                vin = VIN,
                carType = "B01",
                startDate = "2026-10-21",
                endDate = "2026-11-19",
                timeZone = "GMT+08:00",
                pageNum = 1,
                pageSize = 50,
            )

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals(ProtocolConfig.CHARGE_HISTORY_PATH, request.requestUrl?.encodedPath)
            assertTrue(
                request.getHeader("Content-Type").orEmpty().startsWith("application/json"),
            )
            assertTrue(request.getHeader("sign").orEmpty().isNotBlank())
            assertFalse(request.requestUrl?.encodedQuery.orEmpty().contains("signStr="))
            assertFalse(request.requestUrl?.encodedQuery.orEmpty().contains("timespan="))

            val body = JSONObject(request.body.readUtf8())
            assertEquals(VIN, body.getString("vin"))
            assertEquals("2026-10-21", body.getString("startTime"))
            assertEquals("2026-11-19", body.getString("endTime"))
            assertEquals("GMT+08:00", body.getString("timeZone"))
            assertEquals(1, body.getString("pageNum").toInt())
            assertEquals(50, body.getString("pageSize").toInt())
            assertEquals("0", response.optString("result"))

            // signBase = 8 个固定头字段 + 6 个 body 字段，按 key 排序拼接后 HMAC。
            val signFields = mapOf(
                "acceptLanguage" to request.getHeader("acceptLanguage").orEmpty(),
                "channel" to request.getHeader("channel").orEmpty(),
                "deviceId" to request.getHeader("deviceId").orEmpty(),
                "deviceType" to request.getHeader("deviceType").orEmpty(),
                "nonce" to request.getHeader("nonce").orEmpty(),
                "source" to request.getHeader("source").orEmpty(),
                "timestamp" to request.getHeader("timestamp").orEmpty(),
                "version" to request.getHeader("version").orEmpty(),
                "vin" to body.getString("vin"),
                "timeZone" to body.getString("timeZone"),
                "startTime" to body.getString("startTime"),
                "endTime" to body.getString("endTime"),
                "pageNum" to body.getString("pageNum"),
                "pageSize" to body.getString("pageSize"),
            )
            val expectedSign = Crypto.hmacSha256Hex(
                GATEWAY.signKey,
                signFields.toSortedMap().values.joinToString(""),
            )
            assertEquals(expectedSign, request.getHeader("sign"))
        } finally {
            server.shutdown()
        }
    }

    /** 网关签名被业务拒绝后只补一次旧签名，不换 host 重发，避免把真正的错误盖掉。 */
    @Test
    fun `business rejection falls back once without retrying another host`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"result":1,"msg":"No such permission"}"""))
        server.enqueue(MockResponse().setBody("""{"result":1,"msg":"No such permission"}"""))
        server.start()
        try {
            val api = apiPointingAt(server)
            val error = runCatching {
                api.chargeHistory(
                    old = OLD,
                    gateway = GATEWAY,
                    deviceId = "device-1",
                    vin = VIN,
                    carType = "B01",
                    startDate = "2026-10-21",
                    endDate = "2026-11-19",
                    timeZone = "GMT+08:00",
                    pageNum = 1,
                    pageSize = 50,
                )
            }.exceptionOrNull()

            assertTrue(error is ApiException)
            assertEquals(2, server.requestCount)
            assertFalse(server.takeRequest().requestUrl?.encodedQuery.orEmpty().contains("signStr="))
            assertTrue(server.takeRequest().requestUrl?.encodedQuery.orEmpty().contains("signStr="))
        } finally {
            server.shutdown()
        }
    }

    /** 固定主机重定向到本地 MockWebServer；保留 query，才能检查签名元信息。 */
    private fun apiPointingAt(server: MockWebServer): AuthApi {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                val encoded = buildString {
                    append(original.url.encodedPath)
                    original.url.encodedQuery?.let { append("?").append(it) }
                }
                chain.proceed(original.newBuilder().url(server.url(encoded)).build())
            }
            .build()
        return AuthApi(transport = HttpTransport(client), appVersion = "4.6.1")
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
