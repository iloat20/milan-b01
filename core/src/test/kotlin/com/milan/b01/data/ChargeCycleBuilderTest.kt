package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeCycleBuilderTest {

    private val t0 = 1_763_600_000_000L

    private fun minutes(offset: Int) = t0 + offset * 60_000L

    private fun sample(
        offset: Int,
        soc: Double,
        odometerKm: Double?,
        charging: Boolean = false,
    ) = Sample(
        vin = "VIN-TEST",
        atMs = minutes(offset),
        soc = soc,
        charging = charging,
        rangeKm = null,
        odometerKm = odometerKm,
    )

    @Test
    fun `充电结束后只统计里程与 SOC 变化`() {
        val samples = listOf(
            sample(0, 40.0, 6000.0, charging = true),
            sample(60, 90.0, 6000.0, charging = true),
            sample(120, 88.0, 6020.0),
            sample(180, 80.0, 6050.0),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(180))

        assertEquals(50.0, since!!.distanceKm!!, 0.001)
        assertEquals(90.0, since.socFrom, 0.001)
        assertEquals(80.0, since.socTo, 0.001)
        assertFalse(since.chargingNow)
    }

    @Test
    fun `正在充电时基点取上一次已结束的充电并停在本次充电开始`() {
        val samples = listOf(
            sample(0, 40.0, 6000.0, charging = true),
            sample(60, 90.0, 6000.0, charging = true),
            sample(120, 88.0, 6010.0),
            sample(150, 86.0, 6015.0, charging = true),
            sample(180, 95.0, 6015.0, charging = true),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(180))

        assertTrue(since!!.chargingNow)
        // 终点停在本次充电开始前（86%），不能拿正在上升的 95% 做差。
        assertEquals(90.0, since.socFrom, 0.001)
        assertEquals(86.0, since.socTo, 0.001)
        assertEquals(15.0, since.distanceKm!!, 0.001)
    }

    @Test
    fun `刚开始充电不足半个百分点时仍然停在本次充电的起点`() {
        val samples = listOf(
            sample(0, 40.0, 6000.0, charging = true),
            sample(60, 90.0, 6000.0, charging = true),
            sample(120, 88.0, 6000.0),
            sample(150, 86.6, 6005.0, charging = true),
            sample(180, 86.8, 6005.0, charging = true),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(180))

        assertTrue(since!!.chargingNow)
        // 当前充电只涨 0.2%，还没形成 ChargeSession；终点仍是本次充电起点 86.6%。
        assertEquals(90.0, since.socFrom, 0.001)
        assertEquals(86.6, since.socTo, 0.001)
        assertEquals(5.0, since.distanceKm!!, 0.001)
    }

    @Test
    fun `没有充电记录时返回空`() {
        val samples = listOf(
            sample(0, 80.0, 6000.0),
            sample(60, 78.0, 6030.0),
        )

        assertNull(ChargeCycleBuilder.build(samples, nowMs = minutes(60)))
    }

    @Test
    fun `充电采样不足半个百分点时仍能给出里程`() {
        val samples = listOf(
            sample(0, 50.0, 6000.0, charging = true),
            sample(60, 50.2, 6000.0, charging = true),
            sample(120, 48.0, 6020.0),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(120))

        assertEquals(20.0, since!!.distanceKm!!, 0.001)
        assertEquals(50.2, since.socFrom, 0.001)
        assertEquals(48.0, since.socTo, 0.001)
    }

    @Test
    fun `当前充电且没有上一段充电时以本次充电起点为 0 km 基线`() {
        val samples = listOf(
            sample(0, 50.0, 6000.0, charging = true),
            sample(60, 50.2, 6000.0, charging = true),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(60))

        assertTrue(since!!.chargingNow)
        assertEquals(0.0, since.distanceKm!!, 0.001)
        assertEquals(50.0, since.socFrom, 0.001)
        assertEquals(50.0, since.socTo, 0.001)
        assertEquals(minutes(0), since.chargedAtMs)
    }

    @Test
    fun `充电采样没有里程时仍能从驻车 SOC 跳变找回基线`() {
        val samples = listOf(
            sample(0, 30.0, 6000.0),
            sample(60, 50.0, 6000.0),
            sample(120, 50.0, null, charging = true),
            sample(180, 52.0, null, charging = true),
            sample(240, 48.0, 6030.0),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(240))

        assertEquals(30.0, since!!.distanceKm!!, 0.001)
        assertEquals(30.0, since.socFrom, 0.001)
        assertEquals(48.0, since.socTo, 0.001)
    }

    @Test
    fun `当前充电时兜底取上一段充电的最后一条采样`() {
        val samples = listOf(
            sample(0, 40.0, 6000.0, charging = true),
            sample(30, 40.2, 6000.0, charging = true),
            sample(60, 39.0, 6000.0),
            sample(90, 38.0, 6010.0, charging = true),
            sample(120, 39.0, 6010.0, charging = true),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(120))

        assertTrue(since!!.chargingNow)
        assertEquals(10.0, since.distanceKm!!, 0.001)
        assertEquals(40.2, since.socFrom, 0.001)
        assertEquals(38.0, since.socTo, 0.001)
    }

    @Test
    fun `无充电采样时用驻车SOC跳变识别上次充电`() {
        val samples = listOf(
            sample(0, 20.0, 6000.0),
            sample(600, 80.0, 6000.0),
            sample(720, 78.0, 6030.0),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(720))

        assertEquals(30.0, since!!.distanceKm!!, 0.001)
        assertEquals(20.0, since.socFrom, 0.001)
        assertEquals(78.0, since.socTo, 0.001)
    }

    @Test
    fun `SOC跳变但里程也在动时不猜充电`() {
        val samples = listOf(
            sample(0, 20.0, 6000.0),
            sample(600, 80.0, 6010.0),
        )

        assertNull(ChargeCycleBuilder.build(samples, nowMs = minutes(600)))
    }

    @Test
    fun `SOC跳变不足五个百分点时不猜充电`() {
        val samples = listOf(
            sample(0, 20.0, 6000.0),
            sample(600, 24.0, 6000.0),
        )

        assertNull(ChargeCycleBuilder.build(samples, nowMs = minutes(600)))
    }

    @Test
    fun `充电后未行驶时标记为仅驻车`() {
        val samples = listOf(
            sample(0, 40.0, 6000.0, charging = true),
            sample(60, 90.0, 6000.0, charging = true),
            sample(240, 88.0, 6000.0),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(240))

        assertTrue(since!!.idleOnly)
        assertEquals(0.0, since.distanceKm!!, 0.001)
        assertEquals(88.0, since.socTo, 0.001)
    }

    /**
     * 差分测试：复用已建会话的重载必须与"自己重建会话"的原路径逐字段一致。
     *
     * 数据页现在只建一遍会话（性能），两条路径出现任何分歧都会让统计口径悄悄漂移。
     */
    @Test
    fun `里程缺失时不能标记为仅驻车`() {
        val samples = listOf(
            sample(0, 40.0, null, charging = true),
            sample(60, 90.0, null, charging = true),
            sample(240, 88.0, null),
        )

        val since = ChargeCycleBuilder.build(samples, nowMs = minutes(240))

        assertNull(since!!.distanceKm)
        assertFalse(since.idleOnly)
    }

    @Test
    fun `复用会话的重载与原路径结果一致`() {
        val cases = listOf(
            listOf(
                sample(0, 40.0, 6000.0, charging = true),
                sample(60, 90.0, 6000.0, charging = true),
                sample(120, 88.0, 6020.0),
                sample(180, 80.0, 6050.0),
            ),
            listOf(
                sample(0, 40.0, 6000.0, charging = true),
                sample(60, 90.0, 6000.0, charging = true),
                sample(120, 88.0, 6010.0),
                sample(150, 86.0, 6015.0, charging = true),
                sample(180, 95.0, 6015.0, charging = true),
            ),
            listOf(sample(0, 80.0, 6000.0), sample(60, 78.0, 6030.0)),
            listOf(
                sample(0, 40.0, 6000.0, charging = true),
                sample(60, 90.0, 6000.0, charging = true),
                sample(240, 88.0, 6000.0),
            ),
        )

        cases.forEach { samples ->
            val nowMs = samples.last().atMs
            val direct = ChargeCycleBuilder.build(samples, nowMs = nowMs)
            val reused = ChargeCycleBuilder.build(
                samples,
                ChargeSessionBuilder.build(samples),
                nowMs = nowMs,
            )

            assertEquals(direct?.chargedAtMs, reused?.chargedAtMs)
            assertEquals(direct?.socFrom ?: -1.0, reused?.socFrom ?: -1.0, 1e-6)
            assertEquals(direct?.socTo ?: -1.0, reused?.socTo ?: -1.0, 1e-6)
            assertEquals(direct?.distanceKm ?: -1.0, reused?.distanceKm ?: -1.0, 1e-6)
            assertEquals(direct?.chargingNow, reused?.chargingNow)
        }
    }
}
