package com.milan.b01.protocol

import okhttp3.OkHttpClient
import okhttp3.Request

data class RawResponse(val statusCode: Int, val body: String) {
    val isHttpSuccessful: Boolean get() = statusCode in 200..299
}

/**
 * 统一 HTTP 执行入口，便于单测替换。
 *
 * 默认复用 [MilanHttp.client] 这份全局连接池；单测传入重定向到 MockWebServer 的 client。
 */
class HttpTransport(
    private val client: OkHttpClient = MilanHttp.client,
) {
    fun execute(request: Request): RawResponse =
        client.newCall(request).execute().use { response ->
            RawResponse(response.code, response.body.string())
        }
}
