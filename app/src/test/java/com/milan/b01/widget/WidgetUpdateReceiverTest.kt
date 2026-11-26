package com.milan.b01.widget

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 小组件生命周期：哪些广播只重画、哪些还要补一次车况，必须是纯函数可验证的。 */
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
    fun `unknown or missing action is ignored`() {
        assertNull(widgetRefreshPlan(null))
        assertNull(widgetRefreshPlan("android.intent.action.SOMETHING_ELSE"))
    }

    @Test
    fun `refresh action stays stable for manifest`() {
        assertEquals("com.milan.b01.action.REFRESH_WIDGET", WidgetUpdateReceiver.ACTION_REFRESH_WIDGET)
    }
}
