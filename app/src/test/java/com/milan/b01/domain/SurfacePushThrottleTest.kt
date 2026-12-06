package com.milan.b01.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 节流窗口的边界：只测"什么时候该推"，不测推送本身。 */
class SurfacePushThrottleTest {

    private var nowMs = 0L

    private fun throttle(window: Long) = SurfacePushThrottle(window) { nowMs }

    @Test
    fun `首次一定推送`() {
        assertTrue(throttle(60_000).shouldPush("soc=55|locked=true"))
    }

    @Test
    fun `窗口内内容不变则不推`() {
        val throttle = throttle(60_000)
        assertTrue(throttle.shouldPush("same"))
        nowMs = 30_000
        assertFalse(throttle.shouldPush("same"))
    }

    @Test
    fun `窗口耗尽后即使内容不变也推一次`() {
        val throttle = throttle(60_000)
        throttle.shouldPush("same")
        nowMs = 60_000
        assertTrue(throttle.shouldPush("same"))
    }

    @Test
    fun `内容变化立即推送，不受窗口限制`() {
        val throttle = throttle(60_000)
        throttle.shouldPush("soc=55")
        nowMs = 1_000
        assertTrue(throttle.shouldPush("soc=54"))
    }

    @Test
    fun `窗口为零时每轮都推`() {
        val throttle = throttle(0)
        assertTrue(throttle.shouldPush("same"))
        nowMs = 30_000
        assertTrue(throttle.shouldPush("same"))
    }

    @Test
    fun `用户强制刷新不受窗口限制`() {
        val throttle = throttle(60_000)
        assertTrue(throttle.shouldPush("same"))
        nowMs = 1_000
        assertTrue(throttle.shouldPush("same", force = true))
        // 强制刷新会刷新窗口起点：紧接着的轮询仍应被节流，而不是连推两次。
        nowMs = 2_000
        assertFalse(throttle.shouldPush("same"))
    }
}
