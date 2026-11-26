package com.milan.b01.work

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 锁住周期刷新的三条调度规则：未登录不排、读取失败保守排、离线不唤醒。 */
class StatusRefreshScheduleTest {

    @Test
    fun `明确未登录时不再排周期任务`() {
        assertFalse(StatusRefreshSchedule.shouldEnqueue(hasSession = false))
    }

    @Test
    fun `已登录时照常排周期任务`() {
        assertTrue(StatusRefreshSchedule.shouldEnqueue(hasSession = true))
    }

    @Test
    fun `会话读取失败时保持保守调度`() {
        assertTrue(StatusRefreshSchedule.shouldEnqueue(hasSession = null))
    }

    @Test
    fun `周期刷新要求网络可用且电量不低`() {
        val constraints = StatusRefreshSchedule.periodicConstraints()
        assertEquals(NetworkType.CONNECTED, constraints.requiredNetworkType)
        assertTrue(constraints.requiresBatteryNotLow())
    }

    @Test
    fun `旧规格升级后首次启动改走 UPDATE`() {
        assertEquals(
            ExistingPeriodicWorkPolicy.UPDATE,
            StatusRefreshSchedule.effectivePolicy(ExistingPeriodicWorkPolicy.KEEP, storedSpecVersion = 0),
        )
    }

    @Test
    fun `规格未变时启动仍走 KEEP`() {
        assertEquals(
            ExistingPeriodicWorkPolicy.KEEP,
            StatusRefreshSchedule.effectivePolicy(
                ExistingPeriodicWorkPolicy.KEEP,
                storedSpecVersion = StatusRefreshSchedule.SPEC_VERSION,
            ),
        )
    }

    @Test
    fun `设置变更的 UPDATE 不会被降成 KEEP`() {
        assertEquals(
            ExistingPeriodicWorkPolicy.UPDATE,
            StatusRefreshSchedule.effectivePolicy(
                ExistingPeriodicWorkPolicy.UPDATE,
                storedSpecVersion = StatusRefreshSchedule.SPEC_VERSION,
            ),
        )
    }
}
