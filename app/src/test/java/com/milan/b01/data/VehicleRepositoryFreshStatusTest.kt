package com.milan.b01.data

import androidx.test.core.app.ApplicationProvider
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.HttpTransport
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [VehicleRepository] 最近一次成功车况拉取时刻的记录口径：
 * 按 VIN 记、跨 VIN 不串、失败不写、超出新鲜窗口不算新鲜。供收口后跳过与遥测重叠的 0s 全量回拉。
 */
@RunWith(RobolectricTestRunner::class)
class VehicleRepositoryFreshStatusTest {

    private object PlainCipher : StringCipher {
        override fun encrypt(plain: String): String = plain
        override fun decrypt(stored: String): String = stored
    }

    private lateinit var session: SessionRepository

    @Before
    fun setUp() = runBlocking {
        session = SessionRepository(ApplicationProvider.getApplicationContext(), PlainCipher)
        session.clear()
    }

    @Test
    fun `fresh status recorded per vin and not shared across vins`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"signalMap":{"1":"55"}}}"""))
        server.start()
        try {
            session.save(PHONE, oldAuth(), gatewayAuth())
            session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
            val repo = VehicleRepository(session, apiPointingAt(server))

            repo.loadStatus(VIN, CAR_TYPE)

            assertTrue(repo.hasFreshStatus(VIN))
            assertFalse(repo.hasFreshStatus(OTHER_VIN))
            assertEquals(0L, repo.lastStatusAtMs(OTHER_VIN))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `status older than fresh window is not fresh`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(json("""{"result":0,"data":{"signalMap":{"1":"55"}}}"""))
        server.start()
        try {
            session.save(PHONE, oldAuth(), gatewayAuth())
            session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
            val repo = VehicleRepository(session, apiPointingAt(server))

            repo.loadStatus(VIN, CAR_TYPE)
            val at = repo.lastStatusAtMs(VIN)

            assertFalse(repo.hasFreshStatus(VIN, nowMs = at + 4_000L, windowMs = 3_000L))
            assertTrue(repo.hasFreshStatus(VIN, nowMs = at + 1_000L, windowMs = 3_000L))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `no record means not fresh after process restart`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val repo = VehicleRepository(session, apiPointingAt(server))

            assertFalse(repo.hasFreshStatus(VIN))
            assertEquals(0L, repo.lastStatusAtMs(VIN))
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

    private fun oldAuth() = OldAuth(
        accountId = ACCOUNT_ID,
        token = "T".repeat(64),
        refreshToken = "old-refresh",
        tokenExpired = "",
        tokenObtainedAtMs = 0,
    )

    private fun gatewayAuth() = GatewayAuth(
        accountId = ACCOUNT_ID,
        accessToken = "header.eyJleHAiOjB9.OLDOLDOLD",
        refreshToken = "refresh-old",
        signKey = ByteArray(32),
        expiresAtMs = 0,
    )

    private companion object {
        const val PHONE = "13800000000"
        const val ACCOUNT_ID = "1001"
        const val VIN = "LPAB1234567890626"
        const val OTHER_VIN = "LPAB1234567890627"
        const val CAR_TYPE = "B01"
    }
}
