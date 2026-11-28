package com.milan.b01.widget

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 小组件生命周期：哪些广播只重画、哪些还要补一次车况、哪些要画两遍，必须是纯函数可验证的。 */
class WidgetUpdateReceiverTest {

    @Test
    fun `boot and explicit refresh also pull status`() {
        assertTrue(widgetRefreshPlan(Intent.ACTION_BOOT_COMPLETED)!!.refreshStatus)
        assertTrue(widgetRefreshPlan(WidgetUpdateReceiver.ACTION_REFRESH_WIDGET)!!.refreshStatus)
    }

    @Test
    fun `configuration change and package replace only repaint`() {
        assertFalse(widgetRefreshPlan(Intent.ACTION_CONFIGURATION_CHANGED)!!.refreshStatus)
        assertFalse(widgetRefreshPlan(Intent.ACTION_MY_PACKAGE_REPLACED)!!.refreshStatus)
    }

    @Test
    fun `boot and package replace repaint twice for the launcher rebinding`() {
        // 启动器先恢复旧 RemoteViews 再发 APPWIDGET_UPDATE，一遍可能落在它恢复之前。
        assertTrue(widgetRefreshPlan(Intent.ACTION_BOOT_COMPLETED)!!.secondPass)
        assertTrue(widgetRefreshPlan(Intent.ACTION_MY_PACKAGE_REPLACED)!!.secondPass)
    }

    @Test
    fun `configuration change and explicit refresh stay single pass`() {
        assertFalse(widgetRefreshPlan(Intent.ACTION_CONFIGURATION_CHANGED)!!.secondPass)
        assertFalse(widgetRefreshPlan(WidgetUpdateReceiver.ACTION_REFRESH_WIDGET)!!.secondPass)
    }

    @Test
    fun `unknown or missing action is ignored`() {
        assertNull(widgetRefreshPlan(null))
        assertNull(widgetRefreshPlan("android.intent.action.SOMETHING_ELSE"))
    }

    @Test
    fun `refresh action stays stable for manifest`() {
        assertEquals("com.milan.b01.action.REFRESH_WIDGET", WidgetUpdateReceiver.ACTION_REFRESH_WIDGET)
    }
}
