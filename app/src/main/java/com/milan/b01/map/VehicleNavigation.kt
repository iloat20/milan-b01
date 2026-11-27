package com.milan.b01.map

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.net.toUri

/**
 * "导航到车辆"的 URI 构造与落地。
 *
 * 高德 URI 的 `dev=0` 表示传入的是**已经加密的 GCJ-02 坐标**，不需要高德再做国测加密；
 * 这与 [AmapUrls] 的坐标假设保持一致。
 *
 * 依次尝试高德、百度、系统 geo:。注意 Android 11+ 的包可见性：
 * 必须在 Manifest 的 `<queries>` 里声明地图包名与 scheme，否则
 * `resolveActivity` / `queryIntentActivities` 会返回空，误判成"没装地图"。
 */
object VehicleNavigation {

    private const val APP_SOURCE = "com.milan.b01"
    private const val POI_NAME = "我的车"

    private val AMAP_PACKAGES = setOf("com.autonavi.minimap")
    private val BAIDU_PACKAGES = setOf("com.baidu.BaiduMap")
    private val GEO_PACKAGES = setOf(
        "com.google.android.apps.maps",
        "com.autonavi.minimap",
        "com.baidu.BaiduMap",
    )

    fun uriCandidates(latitude: Double, longitude: Double): List<String> {
        val lat = AmapUrls.format(latitude)
        val lon = AmapUrls.format(longitude)
        val name = Uri.encode(POI_NAME)
        return listOf(
            "androidamap://navi?sourceApplication=$APP_SOURCE&poiname=$name" +
                "&lat=$lat&lon=$lon&dev=0&style=2",
            "baidumap://map/direction?destination=latlng:$lat,$lon|name:$name" +
                "&coord_type=gcj02&mode=driving&src=$APP_SOURCE",
            "geo:$lat,$lon?q=$lat,$lon($name)",
        )
    }

    fun resolve(context: Context, latitude: Double, longitude: Double): Intent? {
        val manager = context.packageManager
        return uriCandidates(latitude, longitude)
            .map { uri -> Intent(Intent.ACTION_VIEW, uri.toUri()) }
            .firstNotNullOfOrNull { intent -> firstHandler(manager, intent) }
    }

    /**
     * 用 queryIntentActivities 而不是 resolveActivity：
     * 前者能列出所有可见的 handler，后者在没有默认应用时也会返回 null。
     * 选中后把包名钉死，避免系统再弹"用哪个应用打开"，也避免 geo: 落到浏览器。
     */
    private fun firstHandler(manager: PackageManager, intent: Intent): Intent? {
        val handlers = runCatching {
            manager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull().orEmpty()
        val allowed = allowedPackages(intent.data?.scheme)
        val packageName = handlers.firstNotNullOfOrNull { info ->
            info.activityInfo?.packageName?.takeIf { it in allowed }
        } ?: return null
        return Intent(intent).setPackage(packageName)
    }

    /**
     * `geo:` 只允许落到已知地图包，不能落到任意注册了 geo scheme 的浏览器/第三方应用：
     * 导航 URI 带车辆坐标，交给未知 handler 等于把位置数据随意外发。
     */
    private fun allowedPackages(scheme: String?): Set<String> = when (scheme) {
        "androidamap" -> AMAP_PACKAGES
        "baidumap" -> BAIDU_PACKAGES
        "geo" -> GEO_PACKAGES
        else -> emptySet()
    }

    /** 成功调起返回 true；没有任何地图应用时返回 false。 */
    fun start(context: Context, latitude: Double, longitude: Double): Boolean {
        val intent = resolve(context, latitude, longitude) ?: return false
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
