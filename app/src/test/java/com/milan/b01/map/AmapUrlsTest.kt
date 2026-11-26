package com.milan.b01.map

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AmapUrlsTest {

    private val key = "test-key"

    @Test
    fun `静态图 URL 带高德坐标、尺寸、标注和 Key`() {
        val url = AmapUrls.staticMapUrl(key, 25.831, 114.935)

        assertTrue(url!!.startsWith(AmapUrls.STATIC_MAP_ENDPOINT))
        assertTrue(url.contains("location=114.935000,25.831000"))
        assertTrue(url.contains("zoom=16"))
        assertTrue(url.contains("size=480*240"))
        assertTrue(url.contains("scale=2"))
        // 图钉由 Compose 自己画，底图不叠高德标注，避免跟着蒙层一起变灰。
        assertFalse(url.contains("markers="))
        assertTrue(url.endsWith("key=test-key"))
    }

    @Test
    fun `没有 Key 时不构造地图 URL`() {
        assertNull(AmapUrls.staticMapUrl(null, 25.831, 114.935))
        assertNull(AmapUrls.staticMapUrl("  ", 25.831, 114.935))
        assertNull(AmapUrls.reGeoUrl(null, 25.831, 114.935))
    }

    @Test
    fun `坐标不合法时不构造 URL`() {
        assertFalse(AmapUrls.validCoordinate(null, 114.935))
        assertFalse(AmapUrls.validCoordinate(25.831, null))
        // 车机没定位时上报 (0,0)，不能当成几内亚湾。
        assertFalse(AmapUrls.validCoordinate(0.0, 0.0))
        assertFalse(AmapUrls.validCoordinate(95.0, 114.935))
        assertNull(AmapUrls.staticMapUrl(key, 0.0, 0.0))
        assertNull(AmapUrls.staticMapUrl(key, 95.0, 114.935))
    }

    @Test
    fun `逆地理 URL 使用经度在前、纬度在后`() {
        val url = AmapUrls.reGeoUrl(key, 25.831, 114.935)
        assertTrue(url!!.startsWith(AmapUrls.RE_GEO_ENDPOINT))
        assertTrue(url.contains("location=114.935000,25.831000"))
        assertTrue(url.contains("extensions=base"))
        assertTrue(url.endsWith("key=test-key"))
    }

    @Test
    fun `逆地理解析 formatted_address`() {
        val json = """
            {
              "status": "1",
              "info": "OK",
              "regeocode": {
                "formatted_address": "江西省赣州市章贡区章江街道长征大道赣州市人民政府",
                "addressComponent": { "city": "赣州市" }
              }
            }
        """.trimIndent()

        assertEquals(
            "江西省赣州市章贡区章江街道长征大道赣州市人民政府",
            AmapUrls.parseFormattedAddress(json),
        )
    }

    @Test
    fun `没有结果时 formatted_address 是空数组，不能显示成地址`() {
        val json = """{"status":"1","regeocode":{"formatted_address":[]}}"""
        assertNull(AmapUrls.parseFormattedAddress(json))
    }

    @Test
    fun `接口失败或 JSON 非法时返回空`() {
        assertNull(AmapUrls.parseFormattedAddress("""{"status":"0","info":"INVALID_USER_KEY"}"""))
        assertNull(AmapUrls.parseFormattedAddress("not json"))
    }
}
