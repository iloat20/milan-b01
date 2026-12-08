package com.milan.b01.protocol

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

data class RawResponse(val statusCode: Int, val body: String) {
    val isHttpSuccessful: Boolean get() = statusCode in 200..299
}

/**
 * 在途 HTTP Call 的登记表，用于登出/切换账号时主动阻断已经发出的请求，也用于协程取消。
 *
 * 用 OkHttp 的异步 `enqueue` 而不是阻塞 `execute()`：协程一旦取消，
 * `invokeOnCancellation` 会立刻 `Call.cancel()` 断开 socket，
 * 调用方在 100 毫秒级返回，而不是等读超时的 40 秒。
 *
 * 注意：已经到达服务端的请求无法被客户端撤回，车端动作是否发生仍由服务端回执/遥测裁决；
 * 这不是“撤销已执行指令”的机制，只是阻止尚未完成的请求继续。
 */
object MilanInflight {

    private val calls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())

    /** 执行并登记/注销一个完整请求（含响应体读取）；异常原样抛出。 */
    suspend fun <T> execute(call: Call, block: (Response) -> T): T {
        calls.add(call)
        return try {
            suspendCancellableCoroutine { cont ->
                // 取消发生在 body 读取阶段时，close 掉 socket，让 read() 立刻抛 IOException。
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        calls.remove(call)
                        if (cont.isActive) cont.resumeWith(Result.failure(e))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val value = try {
                            response.use(block)
                        } catch (e: Throwable) {
                            calls.remove(call)
                            if (cont.isActive) cont.resumeWith(Result.failure(e))
                            return
                        }
                        calls.remove(call)
                        if (cont.isActive) cont.resumeWith(Result.success(value))
                    }
                })
            }
        } finally {
            calls.remove(call)
        }
    }

    /** 取消所有在途请求；Canceled 的 Call 会以 IOException 结束，不会走“未送达重发”。 */
    fun cancelAll() {
        calls.forEach { it.cancel() }
    }

    /** 仅用于测试/诊断：当前登记数量。 */
    internal fun activeCount(): Int = calls.size
}

/**
 * 统一 HTTP 执行入口，便于单测替换。
 *
 * 挂起、可取消：默认复用 [MilanHttp.client] 这份全局连接池；单测传入重定向到
 * MockWebServer 的 client。响应体有硬上限：异常大的 body 直接拒绝，避免把
 * 服务端/中间人返回的整块内容读进内存。
 */
class HttpTransport(
    private val client: OkHttpClient = MilanHttp.client,
) {
    suspend fun execute(request: Request): RawResponse {
        val call = client.newCall(request)
        return MilanInflight.execute(call) { response ->
            RawResponse(response.code, readCapped(response))
        }
    }

    private fun readCapped(response: Response): String {
        val body = response.body
        val declared = body.contentLength()
        if (declared > MAX_BODY_BYTES) {
            throw IOException("响应体超过上限：$declared > $MAX_BODY_BYTES")
        }
        val buffer = Buffer()
        val source = body.source()
        while (true) {
            val read = source.read(buffer, READ_CHUNK_BYTES)
            if (read == -1L) break
            if (buffer.size > MAX_BODY_BYTES) {
                throw IOException("响应体超过上限：> $MAX_BODY_BYTES")
            }
        }
        return buffer.readUtf8()
    }

    private companion object {
        /** 车况/能耗响应远小于此值；2 MiB 足以容纳合法报表，又能挡住恶意大 body。 */
        const val MAX_BODY_BYTES = 2L * 1024 * 1024
        const val READ_CHUNK_BYTES = 8L * 1024
    }
}
