package com.milan.b01.ui.login

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.data.DefaultAuthRepository
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.VehicleCapabilityStore
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.HttpTransport
import com.milan.b01.security.SecurityGateway
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 未登录冷启动的装配延迟契约：
 * - 组装登录仓储/能力缓存时，不打开 `vehicle_capabilities` prefs、不构建 OkHttpClient；
 * - 协议层与 client 只在首次真正发短信/登录的 suspend 调用时才构造一次。
 */
@RunWith(RobolectricTestRunner::class)
class LoginAssemblyDeferralTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var session: SessionRepository
    private lateinit var server: MockWebServer

    private object PlainCipher : StringCipher {
        override fun encrypt(plain: String): String = plain
        override fun decrypt(stored: String): String = stored
    }

    private object NoopGateway : SecurityGateway {
        override suspend fun deviceFingerprint(): String = "fp"
    }

    @Before
    fun setUp() = runBlocking<Unit> {
        session = SessionRepository(context, PlainCipher)
        session.clear()
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        session.clear()
        server.shutdown()
    }

    @Test
    fun `login factory does not open capability prefs`() {
        val opened = mutableMapOf<String, Int>()
        val wrapped = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                opened.merge(name!!, 1, Int::plus)
                return baseContext.getSharedPreferences(name, mode)
            }
        }

        // 组装能力缓存对象本身：不能打开 prefs。
        val store = VehicleCapabilityStore(wrapped)
        assertEquals("构造期不得打开 vehicle_capabilities prefs", 0, opened[PREFS] ?: 0)

        // 首次同步读取才打开。
        store.load("account-A", "LPAB1234567890626")
        assertEquals("首次读取才打开一次 prefs", 1, opened[PREFS] ?: 0)
    }

    @Test
    fun `auth client is built on first use, not at factory`() = runBlocking {
        var apiBuilds = 0
        var clientBuilds = 0
        val repo = DefaultAuthRepository(
            sessions = session,
            security = NoopGateway,
            apiProvider = {
                apiBuilds++
                val client = OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val original = chain.request()
                        chain.proceed(
                            original.newBuilder().url(server.url(original.url.encodedPath)).build(),
                        )
                    }
                    .build()
                clientBuilds++
                AuthApi(transport = HttpTransport(client))
            },
        )

        // 组装仓储时：协议层与 client 都还没建。
        assertEquals("组装时不构造 AuthApi", 0, apiBuilds)
        assertEquals("组装时不构建 OkHttpClient", 0, clientBuilds)

        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"result":1}"""))
        repo.sendSms("13800138000")

        // 首次发短信调用：才建一次 AuthApi 与 client。
        assertEquals("首次使用构造一次 AuthApi", 1, apiBuilds)
        assertEquals("首次使用构建一次 OkHttpClient", 1, clientBuilds)

        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"result":1}"""))
        repo.sendSms("13800138000")
        assertEquals("后续复用同一个 AuthApi，不重复构造", 1, apiBuilds)
        assertEquals("后续复用同一个 client，不重复构建", 1, clientBuilds)
    }

    private companion object {
        const val PREFS = "vehicle_capabilities"
    }
}
