package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 充电会话重建：连续充电样本成一段，间隔超 30 分钟断开；只保留 SOC 与时间。 */
class ChargeSessionBuilderTest {

    private fun sample(atMs: Long, soc: Double, charging: Boolean = true) =
        Sample(vin = VIN, atMs = atMs, soc = soc, charging = charging, rangeKm = null, odometerKm = null)

    @Test
    fun `single continuous charge becomes one session`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 30.0),
            sample(start + 10 * 60_000L, 40.0),
            sample(start + 20 * 60_000L, 50.0),
        )

        val sessions = ChargeSessionBuilder.build(samples)

        assertEquals(1, sessions.size)
        val session = sessions.first()
        assertEquals(30.0, session.startSoc, 0.001)
        assertEquals(50.0, session.endSoc, 0.001)
        assertEquals(20.0, session.gainSoc, 0.001)
        assertEquals(start, session.startMs)
        assertEquals(start + 20 * 60_000L, session.endMs)
    }

    /** 采样本就稀疏：断档期间 SOC 仍在上升，说明一直在充，应当合并成一次。 */
    @Test
    fun `gap with rising soc stays one session`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 20.0),
            sample(start + 5 * 60_000L, 30.0),
            sample(start + 5 * 60_000L + 3 * 60 * 60_000L, 80.0),
            sample(start + 5 * 60_000L + 3 * 60 * 60_000L + 10 * 60_000L, 90.0),
        )

        val sessions = ChargeSessionBuilder.build(samples)

        assertEquals(1, sessions.size)
        assertEquals(20.0, sessions[0].startSoc, 0.001)
        assertEquals(90.0, sessions[0].endSoc, 0.001)
        assertEquals(70.0, sessions[0].gainSoc, 0.001)
    }

    /** SOC 回落说明车被开走了，重新插枪要算新的一次。 */
    @Test
    fun `soc drop starts a new session`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 20.0),
            sample(start + 20 * 60_000L, 60.0),
            sample(start + 5 * 60 * 60_000L, 40.0),
            sample(start + 6 * 60 * 60_000L, 80.0),
        )

        val sessions = ChargeSessionBuilder.build(samples)

        assertEquals(2, sessions.size)
        assertEquals(40.0, sessions[0].startSoc, 0.001)
        assertEquals(80.0, sessions[0].endSoc, 0.001)
        assertEquals(20.0, sessions[1].startSoc, 0.001)
        assertEquals(60.0, sessions[1].endSoc, 0.001)
    }

    /** 跨夜充满、App 早上才打开：用"已充满"那次采样补齐结束 SOC。 */
    @Test
    fun `completion sample seen later fills end soc`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 47.0),
            sample(start + 5 * 60_000L, 50.0),
            sample(start + 12 * 60 * 60_000L, 100.0, charging = false),
        )

        val session = ChargeSessionBuilder.build(samples).single()

        assertEquals(47.0, session.startSoc, 0.001)
        assertEquals(100.0, session.endSoc, 0.001)
        assertEquals(53.0, session.gainSoc, 0.001)
        assertEquals(start + 12 * 60 * 60_000L, session.endMs)
    }

    @Test
    fun `non charging samples are ignored`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 50.0, charging = false),
            sample(start + 60_000L, 51.0, charging = false),
        )

        assertTrue(ChargeSessionBuilder.build(samples).isEmpty())
    }

    @Test
    fun `stop sample with unchanged soc keeps the last charge time`() {
        val start = 1_700_000_000_000L
        val stop = start + 40 * 60_000L
        val samples = listOf(
            sample(start, 40.0),
            sample(start + 20 * 60_000L, 55.0),
            sample(start + 30 * 60_000L, 62.0),
            sample(stop, 62.0, charging = false),
        )

        val session = ChargeSessionBuilder.build(samples).single()

        assertEquals(62.0, session.endSoc, 0.001)
        assertEquals(22.0, session.gainSoc, 0.001)
        // 停止样本 SOC 没变，说明充电在最后一个充电样本附近就结束了
        assertEquals(start + 30 * 60_000L, session.endMs)
    }

    @Test
    fun `soc drop inside a session is dropped instead of counted`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 60.0),
            sample(start + 5 * 60_000L, 59.0),
            sample(start + 10 * 60_000L, 58.5, charging = false),
        )

        assertTrue(ChargeSessionBuilder.build(samples).isEmpty())
    }

    @Test
    fun `long gap keeps the session end on the last charging sample`() {
        val start = 1_700_000_000_000L
        val samples = listOf(
            sample(start, 30.0),
            sample(start + 10 * 60_000L, 45.0),
            // 两小时后才再次采样且已停止：充电早已结束，不能把空档算进时长
            sample(start + 130 * 60_000L, 45.0, charging = false),
        )

        val session = ChargeSessionBuilder.build(samples).single()

        assertEquals(start + 10 * 60_000L, session.endMs)
        assertEquals(15.0, session.gainSoc, 0.001)
    }

    private companion object {
        const val VIN = "LLNC0A1B2CD000000"
    }
}
