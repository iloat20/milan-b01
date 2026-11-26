package com.milan.b01.map

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VehicleNavigationTest {

    @Test
    fun `导航依次尝试高德、百度、系统 geo`() {
        val uris = VehicleNavigation.uriCandidates(25.831, 114.935)

        assertEquals(3, uris.size)
        assertTrue(uris[0].startsWith("androidamap://navi?"))
        assertTrue(uris[0].contains("lat=25.831000"))
        assertTrue(uris[0].contains("lon=114.935000"))
        // dev=0：传入的是已经加密的 GCJ-02 坐标，高德不再二次偏移。
        assertTrue(uris[0].contains("dev=0"))
        assertTrue(uris[1].startsWith("baidumap://map/direction?"))
        assertTrue(uris[1].contains("coord_type=gcj02"))
        assertTrue(uris[1].contains("destination=latlng:25.831000,114.935000"))
        assertTrue(uris[2].startsWith("geo:25.831000,114.935000"))
    }

    @Test
    fun `POI 名称做了 URL 编码`() {
        val uri = VehicleNavigation.uriCandidates(25.831, 114.935).first()
        assertTrue(uri.contains("poiname="))
        // "我的车" 编码后不应出现未编码的中文。
        assertTrue(!uri.contains("我的车"))
    }

    @Test
    fun `已安装高德时解析出高德并钉死包名`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = shadowOf(context.packageManager)
        val component = ComponentName("com.autonavi.minimap", "com.autonavi.minimap.NaviActivity")
        manager.addActivityIfNotPresent(component)
        manager.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("androidamap")
            },
        )

        val intent = VehicleNavigation.resolve(context, 25.831, 114.935)

        // 选中后必须带包名：否则系统可能弹选择框，或把 geo: 交给浏览器。
        assertEquals("com.autonavi.minimap", intent?.`package`)
    }
}
