package com.milan.b01.protocol

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class RawResponse(val statusCode: Int, val body: String) {
    val isHttpSuccessful: Boolean get() = statusCode in 200..299
}

/** 统一 HTTP 执行入口，便于单测替换。 */
class HttpTransport(
    private val client: OkHttpClient = defaultClient(),
) {
    fun execute(request: Request): RawResponse =
        client.newCall(request).execute().use { response ->
            RawResponse(response.code, response.body?.string().orEmpty())
        }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .build()
    }
}
