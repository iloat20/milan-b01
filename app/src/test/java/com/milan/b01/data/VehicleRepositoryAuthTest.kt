package com.milan.b01.data

import androidx.test.core.app.ApplicationProvider
import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.HttpTransport
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * 网关 token 续期的回归测试。
 *
 * 曾经的写法在 `attempt` 里刷新凭证后重试时仍用**旧** accessToken（闭包捕获），
 * 于是 401 → 续期 → 重试仍然 401，续期等于没做。这里断言"重试请求带的是新 token"。
 */
/**
 * 单测不依赖 AndroidKeyStore provider；生产仍由 KeystoreCipher 负责加密。
 */
private object PlainCipher : StringCipher {
    override fun encrypt(plain: String): String = plain
    override fun decrypt(stored: String): String = stored
}

@RunWith(RobolectricTestRunner::class)
class VehicleRepositoryAuthTest {

    @Before
    fun clearPersistedState() = runBlocking {
        // appRegion 现在会持久化，测试间必须清理，否则后续用例会跳过 getCarRoute。
        SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher).clear()
    }

    @Test
    fun `retry after refresh carries the renewed access token`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"appRegion":"https://appregion.leapmotor.com"}}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"result":401}"""))
        server.enqueue(json(renewalBody()))
        server.enqueue(json("""{"result":0,"data":{"signalMap":{"1":"55"}}}"""))
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth())
            val repository = VehicleRepository(session, apiPointingAt(server))

            val status = repository.loadStatus(VIN, CAR_TYPE)

            assertEquals(4, server.requestCount)
            // 第 4 个请求是"续期后的重试"，必须带新 token。
            server.takeRequest()
            server.takeRequest()
            server.takeRequest()
            val retried = server.takeRequest()
            assertEquals(NEW_TOKEN, retried.getHeader("token"))
            assertEquals(VIN, status.vin)
            // 新 token 也要落盘，下一次冷启动才能直接用。
            assertEquals(NEW_TOKEN, session.session.first()?.accessToken)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `relogin during 401 retry does not replay old request with new token`() = runBlocking {
        val server = MockWebServer()
        // 第一个 401 延迟返回，给“同账号重新登录”留出插队窗口。
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"result":401}""")
                .setBodyDelay(1, TimeUnit.SECONDS),
        )
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"result":401}"""))
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth())
            session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
            val repository = VehicleRepository(session, apiPointingAt(server))

            val request = async { runCatching { repository.loadStatus(VIN, CAR_TYPE) }.exceptionOrNull() }
            delay(400)
            // 同账号重新登录：epoch 递增，accessToken 换新；旧请求还在等 401。
            session.save(PHONE, oldAuth(), gatewayAuth(accessToken = NEW_TOKEN))

            val error = request.await()
            assertTrue(error is ApiException)
            server.takeRequest()
            val retried = server.takeRequest()
            // 关键：旧请求不能借新会话的 token 重发，否则就是跨会话重放。
            assertEquals(OLD_TOKEN, retried.getHeader("token"))
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `auth failure still fails after one refresh attempt`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"appRegion":"https://appregion.leapmotor.com"}}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"result":401}"""))
        server.enqueue(json(renewalBody()))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"result":401}"""))
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth())
            val repository = VehicleRepository(session, apiPointingAt(server))

            val error = runCatching { repository.loadStatus(VIN, CAR_TYPE) }.exceptionOrNull()

            assertTrue(error is ApiException)
            // 只续期一次、只重试一次，不能无限重发。
            assertEquals(4, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `status refresh renews a nearly expired gateway token before route`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json(renewalBody()))
        server.enqueue(json("""{"result":0,"data":{"appRegion":"https://appregion.leapmotor.com"}}"""))
        server.enqueue(json("""{"result":0,"data":{"signalMap":{"1":"55"}}}"""))
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth(expiresAtMs = System.currentTimeMillis() + 30_000))
            val repository = VehicleRepository(session, apiPointingAt(server))

            repository.loadStatus(VIN, CAR_TYPE)

            // 未修复前只有“路由 + 车况”两个请求，过期 token 直接打到服务端；
            // 修复后必须先续期，再取路由，最后取车况。
            assertEquals(3, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `persisted app region keeps status refresh working after process restart`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"signalMap":{"1":"55"}}}"""))
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth())
            session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
            val repository = VehicleRepository(session, apiPointingAt(server))

            repository.loadStatus(VIN, CAR_TYPE)

            // 已有持久路由时不应再次调用 getCarRoute，避免它偶发拒绝导致整次刷新失败。
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `server collect time is used as capturedAt instead of receive time`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            json("""{"result":0,"data":{"signalMap":{"1":"55"},"collectTime":1700000000}}"""),
        )
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth())
            session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
            val repository = VehicleRepository(session, apiPointingAt(server))

            val status = repository.loadStatus(VIN, CAR_TYPE)

            assertEquals(1_700_000_000_000L, status.capturedAtMs)
            assertEquals(CapturedAtSource.SERVER, status.capturedAtSource)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `timestamp inside signal map is also treated as server time`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            json("""{"result":0,"data":{"signalMap":{"1":"55","timestamp":1700000000}}}"""),
        )
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth())
            session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
            val repository = VehicleRepository(session, apiPointingAt(server))

            val status = repository.loadStatus(VIN, CAR_TYPE)

            assertEquals(1_700_000_000_000L, status.capturedAtMs)
            assertEquals(CapturedAtSource.SERVER, status.capturedAtSource)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `missing server time falls back to receive time but is marked untrusted`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"signalMap":{"1":"55"}}}"""))
        server.start()
        try {
            val session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
            session.save(PHONE, oldAuth(), gatewayAuth())
            session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
            val repository = VehicleRepository(session, apiPointingAt(server))

            val status = repository.loadStatus(VIN, CAR_TYPE)

            assertEquals(CapturedAtSource.RECEIVE_TIME_FALLBACK, status.capturedAtSource)
            assertTrue(status.capturedAtMs > 0L)
        } finally {
            server.shutdown()
        }
    }

    private fun apiPointingAt(server: MockWebServer): AuthApi {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                chain.proceed(original.newBuilder().url(server.url(original.url.encodedPath)).build())
            }
            .build()
        return AuthApi(transport = HttpTransport(client), appVersion = "4.6.1")
    }

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    /** 续期响应：新 token 为三段式，尾部 32 字节，r2/r3 同长度，满足 deriveSignKey 契约。 */
    private fun renewalBody(): String {
        val tail = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 7).toByte() })
        val r2 = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val r3 = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 2).toByte() })
        return """{"result":0,"data":{"accessToken":"$NEW_TOKEN","refreshToken":"refresh-new",
            "signParam":{"r2":"$r2","r3":"$r3"}}}"""
    }

    private fun oldAuth() = OldAuth(
        accountId = ACCOUNT_ID,
        token = "T".repeat(64),
        refreshToken = "old-refresh",
        tokenExpired = "",
        tokenObtainedAtMs = 0,
    )

    private fun gatewayAuth(
        expiresAtMs: Long = 0,
        accessToken: String = OLD_TOKEN,
    ) = GatewayAuth(
        accountId = ACCOUNT_ID,
        accessToken = accessToken,
        refreshToken = "refresh-old",
        signKey = ByteArray(32),
        expiresAtMs = expiresAtMs,
    )

    private companion object {
        const val PHONE = "13800000000"
        const val ACCOUNT_ID = "1001"
        const val VIN = "LPAB1234567890626"
        const val CAR_TYPE = "B01"
        const val OLD_TOKEN = "header.eyJleHAiOjB9.OLDOLDOLD"
        const val NEW_TOKEN = "header.eyJleHAiOjE3OTAwMDAwMDB9.TAILTAILTAIL"
    }
}
