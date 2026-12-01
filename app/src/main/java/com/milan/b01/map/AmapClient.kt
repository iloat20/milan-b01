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
import okhttp3.ResponseBody
import okio.Buffer
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 按解码后的字节数而不是张数计量的位图 LRU。 */
private class BitmapLruCache(maxBytes: Int) : LruCache<String, Bitmap>(maxBytes) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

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

    /** 解码后的位图缓存上限；按 `Bitmap.byteCount` 计数，不按张数。 */
    private const val IMAGE_CACHE_BYTES = 4 * 1024 * 1024

    private val apiKey: String = BuildConfig.AMAP_WEB_KEY.trim()

    val enabled: Boolean get() = apiKey.isNotEmpty()

    /** 复用全局连接池，只把超时收紧：地图失败不该拖住 40 秒的控车超时。 */
    private val http: OkHttpClient by lazy {
        MilanHttp.readClient.newBuilder()
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 一张 960×480 的 RGB_565 位图约 0.9 MB；缓存按**字节**而不是“条数”封顶 4 MiB，
     * 约等于 4 个位置。以前按 8 条计数，8 张 ARGB_8888 会常驻约 14 MB；现在即使
     * 4 张也只要约 3.7 MB。地图本身会被压暗，RGB_565 的色阶损失不可见。
     */
    private val imageCache = BitmapLruCache(IMAGE_CACHE_BYTES)

    private val addressCache = object : LruCache<String, String>(32) {}

    /**
     * 系统内存紧张时释放地图位图；不清则进程后台也会一直抱着几 MB 的解码结果。
     *
     * 只在 running low / complete 级别调用（见 `MilanApplication.onTrimMemory`），
     * 普通 `UI_HIDDEN` 不清：否则每次切后台再回来都要重新下载一次静态图。
     */
    fun trimMemory() {
        imageCache.evictAll()
        addressCache.evictAll()
    }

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
                    val bytes = raw.body.readLimited(MAX_IMAGE_BYTES) ?: run {
                        Log.w(TAG, "static map body exceeds limit")
                        return@withContext null
                    }
                    if (bytes.isEmpty()) return@withContext null
                    // 地图不需要 alpha；RGB_565 直接把每像素从 4 字节降到 2 字节。
                    val options = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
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
                    val bytes = raw.body.readLimited(MAX_JSON_BYTES) ?: run {
                        Log.w(TAG, "regeo body exceeds limit")
                        return@withContext null
                    }
                    val address = AmapUrls.parseFormattedAddress(String(bytes, Charsets.UTF_8))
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

    /** 高德静态地图/逆地理响应上限；防止异常/恶意响应把 `bytes()`/`string()` 读进堆。 */
    private const val MAX_IMAGE_BYTES = 2L * 1024 * 1024
    private const val MAX_JSON_BYTES = 256L * 1024

    /**
     * 流式读取响应体，超过 [maxBytes] 立刻失败并停止读取。
     * 不能只看 Content-Length：chunked 响应没有长度，服务端也可以谎报。
     */
    private fun ResponseBody.readLimited(maxBytes: Long): ByteArray? {
        if (contentLength() > maxBytes) return null
        val source = source()
        val buffer = Buffer()
        var total = 0L
        while (true) {
            val read = source.read(buffer, maxBytes - total + 1)
            if (read == -1L) break
            total += read
            if (total > maxBytes) return null
        }
        return buffer.readByteArray()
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
