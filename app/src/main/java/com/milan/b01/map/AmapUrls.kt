package com.milan.b01.map

import org.json.JSONObject
import java.util.Locale

/**
 * 高德 Web 服务的 URL 构造与响应解析。
 *
 * 全部是纯函数，单测不需要网络：URL 里的经纬度、尺寸、标注和 Key 都能逐项断言，
 * 逆地理响应也只按 `status` 与 `formatted_address` 两个字段取值。
 *
 * 坐标按 **GCJ-02（高德坐标）** 处理：车端上报的国内定位已经是加密坐标，
 * 官方 App 也是直接叠在高德底图上。若实车位置整体偏移约 500m，才需要改成 WGS-84 纠偏。
 */
object AmapUrls {

    const val STATIC_MAP_ENDPOINT = "https://restapi.amap.com/v3/staticmap"
    const val RE_GEO_ENDPOINT = "https://restapi.amap.com/v3/geocode/regeo"

    /** 静态图缩放级别：16 约等于一个街区/停车场的范围。 */
    const val ZOOM = 16

    /** 请求尺寸（逻辑像素）。scale=2 时高德返回 960×480，手机上不糊。 */
    const val MAP_WIDTH = 480
    const val MAP_HEIGHT = 240
    const val SCALE = 2

    fun validCoordinate(latitude: Double?, longitude: Double?): Boolean {
        if (latitude == null || longitude == null) return false
        if (!latitude.isFinite() || !longitude.isFinite()) return false
        if (latitude !in -85.0..85.0 || longitude !in -180.0..180.0) return false
        // 车机没有定位时会上报 (0,0)，那不是"几内亚湾"，是"没数据"。
        return !(latitude == 0.0 && longitude == 0.0)
    }

    fun staticMapUrl(
        apiKey: String?,
        latitude: Double,
        longitude: Double,
        width: Int = MAP_WIDTH,
        height: Int = MAP_HEIGHT,
    ): String? {
        if (apiKey.isNullOrBlank() || !validCoordinate(latitude, longitude)) return null
        val lon = format(longitude)
        val lat = format(latitude)
        // 不要高德自带图钉：它会跟着蒙层一起变灰，位置徽标改由 Compose 叠在地图上方。
        return "$STATIC_MAP_ENDPOINT?location=$lon,$lat&zoom=$ZOOM&size=${width}*$height&scale=$SCALE" +
            "&key=$apiKey"
    }

    fun reGeoUrl(apiKey: String?, latitude: Double, longitude: Double): String? {
        if (apiKey.isNullOrBlank() || !validCoordinate(latitude, longitude)) return null
        return "$RE_GEO_ENDPOINT?location=${format(longitude)},${format(latitude)}" +
            "&extensions=base&radius=200&key=$apiKey"
    }

    /** 高德要求经纬度最多 6 位小数。 */
    fun format(value: Double): String = String.format(Locale.US, "%.6f", value)

    /**
     * 逆地理响应解析。
     *
     * `formatted_address` 在"没有结果"时会返回空数组而不是字符串，
     * 所以不能直接 `optString`——那会得到字符串 "[]"，被当成真实地址显示出来。
     */
    fun parseFormattedAddress(json: String): String? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optString("status") != "1") return null
        val regeocode = root.optJSONObject("regeocode") ?: return null
        val address = regeocode.opt("formatted_address") as? String ?: return null
        return address.trim().takeIf { it.isNotEmpty() }
    }
}
