package com.milan.b01.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.milan.b01.protocol.MilanHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * 远端图片解码（驻车环视照片用）。
 *
 * 项目没有引入图片库，这张图一天也用不到一次，不需要为它加一个依赖：
 * GET 直链 → `BitmapFactory.decodeStream` 就是官方客户端的做法。
 *
 * 两个硬边界：
 * - 只在 IO 线程解码，图片可能有几 MB；
 * - 超过 [MAX_BYTES] 直接放弃，避免异常响应把 `bytes()` 读进堆。
 */
object RemoteImage {

    private const val MAX_BYTES = 12L * 1024 * 1024

    suspend fun decode(url: String): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).get().build()
            MilanHttp.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body
                if (body.contentLength() > MAX_BYTES) return@withContext null
                body.byteStream().use { BitmapFactory.decodeStream(it) }
            }
        } catch (_: Exception) {
            null
        }
    }
}
