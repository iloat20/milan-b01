package com.milan.b01.protocol

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 能耗接口（`GET /carownerservice/v3/api/drivingrecord/mileage/energy/detail`）线上故障回归。
 *
 * 0.4.73 首页「用车数据」显示「请求失败，HTTP 404」由两处叠加造成：
 * 1. F5-余 改写 `sortAndConcat` 后，同名 `nonce` 变成网关头优先且被拼了两次，旧链路网关 `sign` 失配；
 * 2. `EnergyApi` 把 `GLOBAL_HOST` 当回退主机，而该主机没有 `/carownerservice` 路由（恒 404），
 *    最后一个异常覆盖了 appgateway 返回的真实业务错误。
 *
 * 这里锁住：请求只打 appgateway、路径/参数/签名正确，业务错误与 HTTP 404 都按原样抛出。
 */
@RunWith(RobolectricTestRunner::class)
class EnergyApiTest {

    @Test
    fun `recentMileageEnergy 只打 appgateway 且签名使用 query 里的 nonce`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"detail":[{"day":"2026-12-23","accumulatedMileage":12.5}]}}"""))
        server.start()
        val hosts = mutableListOf<String>()
        try {
            val api = apiPointingAt(server, hosts)
            val beginMs = 1_766_419_200_000L
            val endMs = 1_766_476_800_000L

            val response = api.energy.recentMileageEnergy(OLD, GATEWAY, "device-1", VIN, "B01", beginMs, endMs)

            assertEquals(0, response.optInt("result"))
            val request = server.takeRequest()
            val url = requestUrl(request)
            assertEquals("GET", request.method)
            assertEquals(ProtocolConfig.ENERGY_DETAIL_PATH, url.encodedPath)
            assertEquals(VIN, url.queryParameter("vin"))
            assertEquals(beginMs.toString(), url.queryParameter("begintime"))
            assertEquals(endMs.toString(), url.queryParameter("endtime"))
            assertTrue(url.queryParameter("timespan").orEmpty().isNotBlank())
            assertTrue(url.queryParameter("nonce").orEmpty().isNotBlank())
            assertEquals("device-1", url.queryParameter("deviceID"))
            assertTrue(url.queryParameter("signStr").orEmpty().isNotBlank())

            // 只允许命中 appgateway，不得再出现 GLOBAL_HOST 上的 404 回退请求。
            assertEquals(listOf("appgateway.leapmotor.com"), hosts.toList())
            assertEquals(1, server.requestCount)

            // 网关签名必须与 0.4.72 口径一致：固定字段铺底，query（旧链路参数）同名覆盖且每键只拼一次。
            assertEquals(expectedGatewaySign(request, url), request.getHeader("sign"))
            assertTrue(request.getHeader("nonce").orEmpty().isNotBlank())
            assertFalse(request.getHeader("sign").isNullOrBlank())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `energyDetail 带范围主请求路径正确并使用秒级窗口`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"totalmileage":9800,"totalEnergy":1500,"deliveryDays":300}}"""))
        server.start()
        val hosts = mutableListOf<String>()
        try {
            val api = apiPointingAt(server, hosts)
            val beginSec = 1_700_000_000L
            val endSec = 1_766_476_800L

            val response = api.energy.energyDetail(OLD, GATEWAY, "device-1", VIN, "B01", beginSec, endSec)

            assertEquals(9800, response.getJSONObject("data").getInt("totalmileage"))
            val request = server.takeRequest()
            val url = requestUrl(request)
            assertEquals("GET", request.method)
            assertEquals(ProtocolConfig.ENERGY_DETAIL_PATH, url.encodedPath)
            assertEquals(VIN, url.queryParameter("vin"))
            assertEquals(beginSec.toString(), url.queryParameter("begintime"))
            assertEquals(endSec.toString(), url.queryParameter("endtime"))
            assertEquals(listOf("appgateway.leapmotor.com"), hosts.toList())
            assertEquals(1, server.requestCount)
            assertEquals(expectedGatewaySign(request, url), request.getHeader("sign"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `appgateway 业务码 39 原样抛出而不是被 404 回退吞掉`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":39,"message":"信息校验失败,请稍后再试！"}"""))
        server.start()
        val hosts = mutableListOf<String>()
        try {
            val api = apiPointingAt(server, hosts)

            val error = runCatching {
                api.energy.recentMileageEnergy(OLD, GATEWAY, "device-1", VIN, "B01", 1_766_419_200_000L, 1_766_476_800_000L)
            }.exceptionOrNull()

            assertTrue(error is ApiException)
            error as ApiException
            assertEquals("energy_recent", error.stage)
            assertEquals("39", error.businessCode)
            assertNull(error.httpStatus)
            assertTrue(error.message.orEmpty().contains("信息校验失败"))
            assertEquals(listOf("appgateway.leapmotor.com"), hosts.toList())
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `energyDetail 保留首个组合的业务错误不被兜底组合的 404 覆盖`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":39,"message":"信息校验失败,请稍后再试！"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error_msg":"404 Route Not Found"}"""))
        server.start()
        val hosts = mutableListOf<String>()
        try {
            val api = apiPointingAt(server, hosts)

            val error = runCatching {
                api.energy.energyDetail(OLD, GATEWAY, "device-1", VIN, "B01", 1_700_000_000L, 1_766_476_800L)
            }.exceptionOrNull()

            assertTrue(error is ApiException)
            error as ApiException
            assertEquals("energy_detail", error.stage)
            assertEquals("39", error.businessCode)
            assertTrue(error.message.orEmpty().contains("信息校验失败"))
            assertEquals(2, server.requestCount)
            assertEquals(listOf("appgateway.leapmotor.com", "appgateway.leapmotor.com"), hosts.toList())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `网关 404 作为 HTTP 404 抛出且不回退到 GLOBAL_HOST`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error_msg":"404 Route Not Found"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error_msg":"404 Route Not Found"}"""))
        server.start()
        val hosts = mutableListOf<String>()
        try {
            val api = apiPointingAt(server, hosts)

            val detailError = runCatching {
                api.energy.energyDetail(OLD, GATEWAY, "device-1", VIN, "B01", 1_700_000_000L, 1_766_476_800L)
            }.exceptionOrNull()

            assertTrue(detailError is ApiException)
            detailError as ApiException
            assertEquals(404, detailError.httpStatus)
            assertEquals("energy_detail", detailError.stage)
            assertTrue(detailError.message.orEmpty().contains("HTTP 404"))
            assertEquals(2, server.requestCount)
            assertEquals(listOf("appgateway.leapmotor.com", "appgateway.leapmotor.com"), hosts.toList())

            server.takeRequest()
            server.takeRequest()
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error_msg":"404 Route Not Found"}"""))
            val recentError = runCatching {
                api.energy.recentMileageEnergy(OLD, GATEWAY, "device-1", VIN, "B01", 1_766_419_200_000L, 1_766_476_800_000L)
            }.exceptionOrNull()

            assertTrue(recentError is ApiException)
            recentError as ApiException
            assertEquals(404, recentError.httpStatus)
            assertEquals("energy_recent", recentError.stage)
            assertTrue(recentError.message.orEmpty().contains("HTTP 404"))
            assertEquals(3, server.requestCount)
            assertEquals(
                listOf("appgateway.leapmotor.com", "appgateway.leapmotor.com", "appgateway.leapmotor.com"),
                hosts.toList(),
            )
        } finally {
            server.shutdown()
        }
    }

    /** 把固定主机重定向到本地 MockWebServer，同时记录真实命中的主机；路径与 query 原样保留。 */
    private fun apiPointingAt(server: MockWebServer, hosts: MutableList<String>): AuthApi {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                hosts += original.url.host
                val pathAndQuery = original.url.encodedPath +
                    (original.url.encodedQuery?.let { "?$it" } ?: "")
                chain.proceed(original.newBuilder().url(server.url(pathAndQuery)).build())
            }
            .build()
        return AuthApi(transport = HttpTransport(client), appVersion = "4.6.1")
    }

    private fun requestUrl(request: RecordedRequest): HttpUrl = ("https://mock.local" + request.path).toHttpUrl()

    /**
     * 按 0.4.72 的合并语义重算网关 HMAC：
     * 固定签名字段先铺底，旧链路 query 参数（含 timespan/nonce/deviceID/signStr 与业务参数）同名覆盖，
     * 每个 key 只拼一次，按 key 字典序拼接。
     */
    private fun expectedGatewaySign(request: RecordedRequest, url: HttpUrl): String {
        val merged = linkedMapOf(
            "acceptLanguage" to "zh-CN",
            "channel" to "1",
            "deviceId" to request.getHeader("deviceId").orEmpty(),
            "deviceType" to "android",
            "nonce" to request.getHeader("nonce").orEmpty(),
            "source" to "leapmotor",
            "timestamp" to request.getHeader("timestamp").orEmpty(),
            "version" to request.getHeader("version").orEmpty(),
        )
        for (key in url.queryParameterNames) {
            url.queryParameter(key)?.let { merged[key] = it }
        }
        val signBase = merged.keys.sorted().joinToString("") { merged.getValue(it) }
        return Crypto.hmacSha256Hex(GATEWAY.signKey, signBase)
    }

    private fun json(body: String): MockResponse = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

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
            signKey = ByteArray(32) { (it + 1).toByte() },
            expiresAtMs = 0,
        )
    }
}
