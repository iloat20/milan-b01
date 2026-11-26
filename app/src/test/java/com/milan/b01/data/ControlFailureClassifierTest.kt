package com.milan.b01.data

import com.milan.b01.protocol.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 失败归因：同一句"操作失败"背后必须能分出用户下一步该做什么。 */
class ControlFailureClassifierTest {

    @Test
    fun `connection failure is definitely not delivered`() {
        val failure = classify(
            ApiException("网络请求失败：ConnectException", stage = "control", notDelivered = true),
        )

        assertEquals(ControlFailureKind.NOT_DELIVERED, failure.kind)
        assertTrue(failure.retryable)
        assertTrue(failure.userMessage.contains("没有发出"))
    }

    @Test
    fun `auth failure asks for a new login`() {
        val failure = classify(
            ApiException("登录已失效", httpStatus = 401, stage = "control"),
        )

        assertEquals(ControlFailureKind.AUTH_EXPIRED, failure.kind)
        assertFalse(failure.retryable)
        assertTrue(failure.userMessage.contains("重新登录"))
    }

    @Test
    fun `missing operation password is distinct from a wrong one`() {
        val missing = classify(
            ApiException("需要操作密码才能控车，请先设置", stage = "control"),
        )
        val wrong = classify(
            ApiException("上锁失败(1): 操作密码不正确", stage = "control", businessCode = "1"),
        )

        assertEquals(ControlFailureKind.PASSWORD_REQUIRED, missing.kind)
        assertFalse(wrong.kind == ControlFailureKind.PASSWORD_REQUIRED)
        assertEquals(ControlFailureKind.PASSWORD_INVALID, wrong.kind)
        assertTrue(wrong.needsPassword)
        assertTrue(wrong.userMessage.contains("重新输入"))
    }

    @Test
    fun `rate limited asks the user to wait`() {
        val failure = classify(
            ApiException("上锁失败(9): 操作过于频繁", stage = "control", businessCode = "9"),
        )

        assertEquals(ControlFailureKind.RATE_LIMITED, failure.kind)
        assertTrue(failure.retryable)
        assertTrue(failure.userMessage.contains("稍后"))
    }

    @Test
    fun `asleep vehicle is retryable after waking`() {
        val failure = classify(
            ApiException("上锁失败(5): 车辆已休眠", stage = "control", businessCode = "5"),
        )

        assertEquals(ControlFailureKind.VEHICLE_ASLEEP, failure.kind)
        assertTrue(failure.retryable)
        assertTrue(failure.userMessage.contains("唤醒"))
    }

    @Test
    fun `vehicle rejection keeps the server reason and is not retryable`() {
        val failure = classify(
            ApiException("解锁失败(6): 充电中不可解锁充电口", stage = "control", businessCode = "6"),
        )

        assertEquals(ControlFailureKind.VEHICLE_REJECTED, failure.kind)
        assertFalse(failure.retryable)
        assertTrue(failure.userMessage.contains("充电中不可解锁充电口"))
        assertTrue(failure.userMessage.contains("车辆当前状态不允许"))
    }

    @Test
    fun `interrupted command tells the user to refresh before retrying`() {
        val failure = classify(
            ApiException("上锁失败(7): 车辆状态已变化", stage = "control", businessCode = "7"),
        )

        assertEquals(ControlFailureKind.INTERRUPTED, failure.kind)
        assertTrue(failure.retryable)
        assertTrue(failure.userMessage.contains("刷新车况"))
    }

    @Test
    fun `control stage without a business code is unknown delivery not failure`() {
        val failure = classify(
            ApiException("读取响应超时", stage = "control", notDelivered = false),
        )

        assertEquals(ControlFailureKind.DELIVERY_UNKNOWN, failure.kind)
        assertFalse(failure.retryable)
        assertTrue(failure.userMessage.contains("请勿重复操作"))
    }

    @Test
    fun `generic failure is still attributable as unknown`() {
        val failure = classify(IllegalStateException("boom"))
        assertEquals(ControlFailureKind.UNKNOWN, failure.kind)
        assertTrue(failure.userMessage.contains("稍后重试"))
    }

    private fun classify(error: Throwable) = ControlFailureClassifier.classify(error, "上锁")
}
