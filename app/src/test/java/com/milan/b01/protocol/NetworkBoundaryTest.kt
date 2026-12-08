package com.milan.b01.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** P1-1：远端主机白名单、HTTPS、纯 origin、响应体上限与不跟随重定向。 */
class NetworkBoundaryTest {

    @Test
    fun `official hosts are accepted and normalized`() {
        assertEquals(
            "https://appregion.leapmotor.com",
            MilanEndpoints.requireBaseUrl(" https://appregion.leapmotor.com/ ", "route"),
        )
        assertEquals(
            "https://leapmotor.cn",
            MilanEndpoints.requireBaseUrl("https://leapmotor.cn", "route"),
        )
        assertEquals(
            "https://app-center.leapmotor.com",
            MilanEndpoints.requireBaseUrl("https://APP-CENTER.leapmotor.com/", "center"),
        )
        // 国内路由真实主机：P2-3 收窄后曾把这两个官方主机误拒，导致车况刷新全挂。
        assertEquals(
            "https://vehicle.leapmotor.com",
            MilanEndpoints.requireBaseUrl("https://vehicle.leapmotor.com", "vehicle_status"),
        )
        assertEquals(
            "https://appgateway.leapmotor.com",
            MilanEndpoints.requireBaseUrl("https://appgateway.leapmotor.com", "center"),
        )
        assertEquals(
            "https://app-gw-global-master.leapmotor.com",
            MilanEndpoints.requireBaseUrl("https://app-gw-global-master.leapmotor.com", "route"),
        )
        assertEquals(
            "https://appuser.leapmotor.cn",
            MilanEndpoints.requireBaseUrl("https://appuser.leapmotor.cn", "login"),
        )
    }

    @Test
    fun `host lookalikes and non-origin values are rejected`() {
        val rejected = listOf(
            "",
            "http://appregion.leapmotor.com",
            "https://appregion.leapmotor.com:8443",
            "https://appregion.leapmotor.com/path",
            "https://appregion.leapmotor.com?a=1",
            "https://appregion.leapmotor.com#fragment",
            "https://appregion.leapmotor.com.evil.example",
            "https://vehicle.leapmotor.com.evil.example",
            "https://leapmotor.com@evil.example",
            "https://evil-leapmotor.com",
            "https://evil.leapmotor.com",
            "ftp://appregion.leapmotor.com",
        )
        rejected.forEach { value ->
            val error = runCatching {
                MilanEndpoints.requireBaseUrl(value, "route")
            }.exceptionOrNull()
            assertTrue("应拒绝：$value，实际：$error", error is ApiException)
        }
    }

    @Test
    fun `redirects are disabled on the shared clients`() {
        assertFalse(MilanHttp.client.followRedirects)
        assertFalse(MilanHttp.client.followSslRedirects)
        assertFalse(MilanHttp.controlClient.followRedirects)
        assertFalse(MilanHttp.controlClient.followSslRedirects)
    }

    @Test
    fun `a 3xx is returned as-is and the custom auth header is not forwarded`() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", serverUrl(server) + "/steal"),
        )
        server.enqueue(MockResponse().setBody("""{"result":"0"}"""))
        try {
            val response = HttpTransport(MilanHttp.client).execute(
                Request.Builder()
                    .url(server.url("/control"))
                    .header("token", "secret-token")
                    .build(),
            )
            assertEquals(302, response.statusCode)
            // 没有跟随重定向：第二个响应不能被消费，token 也不会出现在 /steal。
            assertEquals(1, server.requestCount)
            assertFalse(server.takeRequest().getHeader("token").isNullOrBlank())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `oversized response body is rejected`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("x".repeat(2 * 1024 * 1024 + 1)))
        server.start()
        try {
            val error = runCatching {
                HttpTransport(OkHttpClient()).execute(
                    Request.Builder().url(server.url("/big")).build(),
                )
            }.exceptionOrNull()
            assertTrue("应拒绝超大响应，实际：$error", error is IOException)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `inflight registry is empty after a completed call`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"result":"0"}"""))
        server.start()
        try {
            HttpTransport(OkHttpClient()).execute(
                Request.Builder().url(server.url("/ok")).build(),
            )
            assertEquals(0, MilanInflight.activeCount())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `cancelAll interrupts an in-flight call`() {
        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse()
                .setBody("""{"result":"0"}""")
                .setBodyDelay(2, TimeUnit.SECONDS),
        )
        val error = AtomicReference<Throwable?>()
        try {
            val worker = Thread {
                error.set(
                    runCatching {
                        runBlocking {
                            HttpTransport(OkHttpClient()).execute(
                                Request.Builder().url(server.url("/slow")).build(),
                            )
                        }
                    }.exceptionOrNull(),
                )
            }
            worker.start()
            // 等请求真正进入 HttpTransport 的登记表，再模拟登出取消。
            var waitedMs = 0
            while (MilanInflight.activeCount() == 0 && waitedMs < 2_000) {
                Thread.sleep(10)
                waitedMs += 10
            }
            assertEquals(1, MilanInflight.activeCount())
            server.takeRequest(2, TimeUnit.SECONDS)
            MilanInflight.cancelAll()
            worker.join(5_000)
            assertTrue("应被取消，实际：${error.get()}", error.get() is IOException)
        } finally {
            MilanInflight.cancelAll()
            server.shutdown()
        }
    }

    /** 协程取消必须立刻断开 socket，而不是等 OkHttp 的读超时（以前 40 秒）。 */
    @Test
    fun `coroutine cancellation cancels the in-flight call`() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse()
                .setBody("""{"result":"0"}""")
                .setBodyDelay(10, TimeUnit.SECONDS),
        )
        try {
            val job = launch(Dispatchers.IO) {
                HttpTransport(OkHttpClient()).execute(
                    Request.Builder().url(server.url("/cancel")).build(),
                )
            }
            // 等请求真正到服务端、响应头已回、body 还在延迟读取，再取消。
            server.takeRequest(2, TimeUnit.SECONDS)
            delay(100)
            assertEquals(1, MilanInflight.activeCount())
            val startedAt = System.nanoTime()
            job.cancelAndJoin()
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            assertTrue("取消耗时应小于 500ms，实际 ${elapsedMs}ms", elapsedMs < 500)
            assertEquals(0, MilanInflight.activeCount())
        } finally {
            MilanInflight.cancelAll()
            server.shutdown()
        }
    }

    private fun serverUrl(server: MockWebServer): String = server.url("/").toString().trimEnd('/')
}
