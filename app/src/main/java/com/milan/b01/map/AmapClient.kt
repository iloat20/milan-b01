package com.milan.b01.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import com.milan.b01.BuildConfig
import com.milan.b01.protocol.MilanHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 高德 Web 服务客户端：静态地图 + 逆地理编码。
 *
 * 三条硬约束：
 * 1. 只在 IO 线程读响应体，主线程不做网络/解码（G4 的 StrictMode 会抓）；
 * 2. 进程级缓存按**坐标取整**做键，车在停车场里 GPS 抖动几米不会每次都重新下载一张图；
 * 3. Key 缺失或接口失败只让这一张卡降级，不向上抛错、不影响车况主流程。
 */
object AmapClient {

    private const val TAG = "MilanAmap"

    private val apiKey: String = BuildConfig.AMAP_WEB_KEY.trim()

    val enabled: Boolean get() = apiKey.isNotEmpty()

    /** 复用全局连接池，只把超时收紧：地图失败不该拖住 40 秒的控车超时。 */
    private val http: OkHttpClient by lazy {
        MilanHttp.client.newBuilder()
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /** 一张 960×480 的 PNG 解码后约 1.8 MB；保留最近 8 个位置，覆盖常见 GPS 抖动。 */
    private val imageCache = object : LruCache<String, Bitmap>(8) {}

    private val addressCache = object : LruCache<String, String>(32) {}

    fun imageCacheKey(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.4f,%.4f", latitude, longitude)

    /** 地址按约 11m 取整：停车时 GPS 抖动几米不该反复消耗逆地理配额。 */
    fun addressCacheKey(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.4f,%.4f", latitude, longitude)

    suspend fun staticMap(latitude: Double, longitude: Double): Bitmap? {
        if (!enabled || !AmapUrls.validCoordinate(latitude, longitude)) return null
        val cacheKey = imageCacheKey(latitude, longitude)
        imageCache.get(cacheKey)?.let { return it }

        val url = AmapUrls.staticMapUrl(apiKey, latitude, longitude) ?: return null
        val request = Request.Builder()
            .url(url)
            .header("Accept", "image/*")
            .build()

        return withContext(Dispatchers.IO) {
            try {
                val response = await(request)
                response.use { raw ->
                    if (!raw.isSuccessful) {
                        Log.w(TAG, "static map http ${raw.code}")
                        return@withContext null
                    }
                    val bytes = raw.body.bytes()
                    if (bytes.isEmpty()) return@withContext null
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bitmap == null) {
                        Log.w(TAG, "static map decode failed")
                        return@withContext null
                    }
                    imageCache.put(cacheKey, bitmap)
                    bitmap
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "static map failed", error)
                null
            }
        }
    }

    suspend fun reverseGeocode(latitude: Double, longitude: Double): String? {
        if (!enabled || !AmapUrls.validCoordinate(latitude, longitude)) return null
        val cacheKey = addressCacheKey(latitude, longitude)
        addressCache.get(cacheKey)?.let { return it }

        val url = AmapUrls.reGeoUrl(apiKey, latitude, longitude) ?: return null
        val request = Request.Builder().url(url).build()

        return withContext(Dispatchers.IO) {
            try {
                val response = await(request)
                response.use { raw ->
                    if (!raw.isSuccessful) {
                        Log.w(TAG, "regeo http ${raw.code}")
                        return@withContext null
                    }
                    val address = AmapUrls.parseFormattedAddress(raw.body.string())
                    if (address != null) addressCache.put(cacheKey, address)
                    address
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "regeo failed", error)
                null
            }
        }
    }

    /**
     * 把 OkHttp 的异步回调桥接成可取消的挂起函数。
     *
     * 直接 `execute()` 会阻塞到 8 秒超时；页面切走时协程已经取消，线程还在等。
     * `invokeOnCancellation` 取消 Call，离开屏幕就立刻断开。
     */
    private suspend fun await(request: Request): Response = suspendCancellableCoroutine { cont ->
        val call = http.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    // 协程已经取消：没人消费这个响应，必须在这里关掉，否则连接池泄漏。
                    response.close()
                }
            }
        })
    }
}
