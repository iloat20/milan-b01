package com.milan.b01.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionReloadBackoffTest {

    @Test
    fun `failure backoff grows exponentially and caps at one minute`() {
        assertEquals(1_000L, SessionReloadBackoff.delayFor(1))
        assertEquals(2_000L, SessionReloadBackoff.delayFor(2))
        assertEquals(4_000L, SessionReloadBackoff.delayFor(3))
        assertEquals(8_000L, SessionReloadBackoff.delayFor(4))
        assertEquals(16_000L, SessionReloadBackoff.delayFor(5))
        assertEquals(32_000L, SessionReloadBackoff.delayFor(6))
        assertEquals(60_000L, SessionReloadBackoff.delayFor(7))
        assertEquals(60_000L, SessionReloadBackoff.delayFor(100))
    }
}
