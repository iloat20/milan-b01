package probe

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthProbeTest {
    private lateinit var server: MockWebServer
    private lateinit var probe: AuthProbe

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        probe = AuthProbe(
            baseUrl = server.url("/").toString().trimEnd('/'),
            appVersion = "test-version",
            encryptPhone = { "cipher" },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `send sms puts rsa phone in query`() {
        server.enqueue(MockResponse().setBody("""{"code":0,"result":0,"message":"ok"}"""))
        probe.sendSms("13800138000", "d".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.SMS_PATH, request.requestUrl!!.encodedPath)
        val phoneNo = request.requestUrl!!.queryParameter("phoneNo")!!
        assertTrue(phoneNo.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertEquals("Android", request.getHeader("APPPlatform"))
    }

    @Test
    fun `login sends smDeviceId and os`() {
        server.enqueue(MockResponse().setBody("""{"code":0,"result":0,"message":"ok"}"""))
        probe.login("cipher", "123456", "d".repeat(32), "s".repeat(32))

        val request = server.takeRequest()
        assertEquals(Protocol.LOGIN_PATH, request.requestUrl!!.encodedPath)
        assertEquals("123456", request.requestUrl!!.queryParameter("smsCode"))
        assertEquals("s".repeat(32), request.requestUrl!!.queryParameter("smDeviceId"))
        assertEquals("android", request.requestUrl!!.queryParameter("os"))
    }
}
