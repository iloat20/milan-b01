package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 总里程交叉校验：只在同一时间窗内下结论，且不一致时必须同时保留两个读数。 */
class MileageConsistencyTest {

    @Test
    fun `close readings at the same time are consistent`() {
        val result = MileageConsistency.compare(
            vehicleKm = 6105.4,
            vehicleAtMs = 1_000L,
            serverKm = 6105.0,
            serverAtMs = 2_000L,
        )

        assertEquals(MileageAlignment.CONSISTENT, result.status)
        assertEquals(0.4, result.absoluteDeltaKm!!, 0.001)
        assertEquals(1_000L, result.gapMs)
    }

    @Test
    fun `aligned readings beyond tolerance are divergent and keep both values`() {
        val result = MileageConsistency.compare(
            vehicleKm = 6120.0,
            vehicleAtMs = 1_000L,
            serverKm = 6105.0,
            serverAtMs = 2_000L,
        )

        assertEquals(MileageAlignment.DIVERGENT, result.status)
        assertEquals(15.0, result.deltaKm!!, 0.001)
        assertEquals(6120.0, result.vehicleKm)
        assertEquals(6105.0, result.serverKm)
    }

    @Test
    fun `readings far apart in time get no verdict`() {
        val result = MileageConsistency.compare(
            vehicleKm = 6120.0,
            vehicleAtMs = 1_000L,
            serverKm = 6105.0,
            serverAtMs = 1_000L + 60 * 60_000L,
        )

        assertEquals(MileageAlignment.NOT_ALIGNED, result.status)
        assertEquals(60 * 60_000L, result.gapMs)
    }

    @Test
    fun `missing one side is single source not a mismatch`() {
        val result = MileageConsistency.compare(
            vehicleKm = null,
            vehicleAtMs = null,
            serverKm = 6105.0,
            serverAtMs = 2_000L,
        )

        assertEquals(MileageAlignment.SINGLE_SOURCE, result.status)
        assertNull(result.deltaKm)
    }

    @Test
    fun `divergent copy names both values without inventing an authority`() {
        val result = MileageConsistency.compare(6120.0, 1_000L, 6105.0, 2_000L)
        val headline = MileageConsistencyCopy.headline(result)
        val values = MileageConsistencyCopy.values(result)

        assertTrue(headline.contains("不一致"))
        assertTrue(headline.contains("15 km"))
        // 两个来源都可能过期/口径不同；没有证据就宣布谁是权威，会诱导用户按错数字判断。
        assertTrue(headline.contains("两个来源数值均保留"))
        assertFalse(headline.contains("以车端总里程为准"))
        assertTrue(values.contains("App 车况 6120 km"))
        assertTrue(values.contains("接口 6105 km"))
    }

    @Test
    fun `not aligned copy refuses to call it consistent`() {
        val result = MileageConsistency.compare(6120.0, 1_000L, 6105.0, 1_000L + 59 * 60_000L)
        val headline = MileageConsistencyCopy.headline(result)

        assertTrue(headline.contains("未做一致性判断"))
        assertTrue(headline.contains("59 分钟"))
        assertFalse(headline.contains("一致（"))
    }

    @Test
    fun `single source copy says it cannot cross check`() {
        val result = MileageConsistency.compare(null, null, 6105.0, 2_000L)
        assertEquals("只有单一来源，无法交叉校验", MileageConsistencyCopy.headline(result))
    }
}
