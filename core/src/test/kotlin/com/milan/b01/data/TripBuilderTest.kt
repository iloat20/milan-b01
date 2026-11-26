package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripBuilderTest {

    private fun sample(
        atMs: Long,
        soc: Double,
        odometerKm: Double?,
        charging: Boolean = false,
        rangeKm: Double? = null,
    ) = Sample(
        vin = "VIN-TEST",
        atMs = atMs,
        soc = soc,
        charging = charging,
        rangeKm = rangeKm,
        odometerKm = odometerKm,
    )

    private fun minutes(base: Long, offset: Int) = base + offset * 60_000L

    /** 10:00 起，每 15 分钟一条。 */
    private val t0 = 1_763_600_000_000L

    @Test
    fun `按里程表增长切分行程，停车处断开`() {
        val samples = listOf(
            sample(minutes(t0, 0), 80.0, 1000.0),
            sample(minutes(t0, 15), 78.0, 1015.0),
            sample(minutes(t0, 30), 76.0, 1030.0),
            sample(minutes(t0, 45), 76.0, 1030.0),
            sample(minutes(t0, 75), 76.0, 1030.0),
            sample(minutes(t0, 90), 74.0, 1045.0),
        )

        val trips = TripBuilder.build(samples)

        assertEquals(2, trips.size)
        // 倒序：最近一段在前（15 km），较早的一段 30 km
        assertEquals(15.0, trips[0].distanceKm, 0.001)
        assertEquals(30.0, trips[1].distanceKm, 0.001)
        // SOC 下降只作为采样事实保留，不折算成 kWh 或百公里电耗。
        assertEquals(2.0, trips[0].socDrop, 0.001)
        assertEquals(4.0, trips[1].socDrop, 0.001)
    }

    @Test
    fun `续航按起止采样计算净下降 缺失时保持空`() {
        val samples = listOf(
            sample(minutes(t0, 0), 80.0, 1000.0, rangeKm = 500.0),
            sample(minutes(t0, 15), 79.5, 1002.0, rangeKm = 497.0),
            sample(minutes(t0, 30), 79.0, 1004.0, rangeKm = 498.0),
        )

        val trips = TripBuilder.build(samples)
        assertEquals(1, trips.size)
        assertEquals(2.0, trips[0].rangeDropKm!!, 0.001)

        val noRange = TripBuilder.build(
            listOf(
                sample(minutes(t0, 0), 80.0, 1000.0),
                sample(minutes(t0, 15), 79.0, 1002.0),
            ),
        )
        assertNull(noRange[0].rangeDropKm)
    }

    @Test
    fun `充电区间不计入行程`() {
        val samples = listOf(
            sample(minutes(t0, 0), 40.0, 1000.0, charging = true),
            sample(minutes(t0, 15), 45.0, 1000.0, charging = true),
            sample(minutes(t0, 30), 50.0, 1000.0, charging = true),
        )

        assertTrue(TripBuilder.build(samples).isEmpty())
    }

    @Test
    fun `不足一公里的挪车不算行程`() {
        val samples = listOf(
            sample(minutes(t0, 0), 80.0, 1000.0),
            sample(minutes(t0, 10), 80.0, 1000.4),
        )

        assertTrue(TripBuilder.build(samples).isEmpty())
    }

    @Test
    fun `短行程仍保留里程与 SOC 变化`() {
        val samples = listOf(
            sample(minutes(t0, 0), 80.0, 1000.0),
            sample(minutes(t0, 10), 79.0, 1002.0),
        )

        val trips = TripBuilder.build(samples)
        assertEquals(1, trips.size)
        assertEquals(2.0, trips[0].distanceKm, 0.001)
        assertEquals(1.0, trips[0].socDrop, 0.001)
    }

    @Test
    fun `采样断档超过三小时会断开行程`() {
        val samples = listOf(
            sample(minutes(t0, 0), 80.0, 1000.0),
            sample(minutes(t0, 15), 78.0, 1015.0),
            sample(minutes(t0, 200), 76.0, 1030.0),
            sample(minutes(t0, 215), 74.0, 1045.0),
        )

        val trips = TripBuilder.build(samples)

        // 断档前后各成一段，而不是被拼成 45 km 的一趟。
        assertEquals(2, trips.size)
        assertEquals(15.0, trips[0].distanceKm, 0.001)
        assertEquals(15.0, trips[1].distanceKm, 0.001)
    }
}
