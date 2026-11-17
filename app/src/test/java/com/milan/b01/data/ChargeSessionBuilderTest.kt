package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 充电会话重建：连续充电样本成一段，间隔超 30 分钟断开。 */
class ChargeSessionBuilderTest {

    private fun sample(atMs: Long, soc: Double, charging: Boolean = true) =
        StatusSample(id = 0, vin = VIN, atMs = atMs, soc = soc, charging = charging, rangeKm = null, odometerKm = null)

    @Test
    fun `single continuous charge becomes one session`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 30.0),
            sample(start + 10 * 60_000L, 40.0),
            sample(start + 20 * 60_000L, 50.0),
        )

        val sessions = ChargeSessionBuilder.build(samples, batteryKwh = 50.0)

        assertEquals(1, sessions.size)
        val session = sessions.first()
        assertEquals(30.0, session.startSoc, 0.001)
        assertEquals(50.0, session.endSoc, 0.001)
        assertEquals(10.0, session.energyKwh, 0.001)
        assertEquals(start, session.startMs)
        assertEquals(start + 20 * 60_000L, session.endMs)
    }

    @Test
    fun `gap above 30 minutes splits sessions`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 20.0),
            sample(start + 5 * 60_000L, 30.0),
            sample(start + 5 * 60_000L + 31 * 60_000L, 40.0),
            sample(start + 5 * 60_000L + 36 * 60_000L, 60.0),
        )

        val sessions = ChargeSessionBuilder.build(samples, batteryKwh = 40.0)

        assertEquals(2, sessions.size)
        // 结果按开始时间倒序
        assertEquals(40.0, sessions[0].startSoc, 0.001)
        assertEquals(8.0, sessions[0].energyKwh, 0.001)
        assertEquals(20.0, sessions[1].startSoc, 0.001)
        assertEquals(4.0, sessions[1].energyKwh, 0.001)
    }

    @Test
    fun `non charging samples are ignored`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 50.0, charging = false),
            sample(start + 60_000L, 51.0, charging = false),
        )

        assertTrue(ChargeSessionBuilder.build(samples, batteryKwh = 50.0).isEmpty())
    }

    private companion object {
        const val VIN = "LLNC0A1B2CD000000"
    }
}
