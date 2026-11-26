package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TTL 分级是安全边界：敏感动作不能被网络恢复后无限期补发。 */
class ControlCommandTtlTest {

    @Test
    fun `sensitive actions expire before safe-direction actions`() {
        assertEquals(ControlCommandTtl.SENSITIVE_TTL_MS, ControlCommandTtl.ttlMs("解锁"))
        assertEquals(ControlCommandTtl.SENSITIVE_TTL_MS, ControlCommandTtl.ttlMs("开后备箱"))
        assertEquals(ControlCommandTtl.SAFE_DIRECTION_TTL_MS, ControlCommandTtl.ttlMs("上锁"))
        assertTrue(ControlCommandTtl.ttlMs("解锁") < ControlCommandTtl.ttlMs("上锁"))
    }

    @Test
    fun `climate and charging get a bounded window`() {
        assertEquals(ControlCommandTtl.CLIMATE_TTL_MS, ControlCommandTtl.ttlMs("开空调"))
        assertEquals(ControlCommandTtl.CLIMATE_TTL_MS, ControlCommandTtl.ttlMs("开始充电"))
        assertEquals(ControlCommandTtl.DEFAULT_TTL_MS, ControlCommandTtl.ttlMs("未知指令"))
    }

    @Test
    fun `expiry is anchored to enqueue time`() {
        assertEquals(
            1_000L + ControlCommandTtl.SENSITIVE_TTL_MS,
            ControlCommandTtl.expiresAt("解锁", 1_000L),
        )
    }
}
