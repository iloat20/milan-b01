package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守恒律（对账）测试：合成 30 天样本，断言聚合结果满足采样恒等式。
 *
 * 对应 `docs/perf-and-stats-spec.md` 第五节。fixture 是刻意构造的"能算清"场景：
 * 每天三段行驶（每段 6 km / SOC -1%），每 5 天充一次电（SOC +10%，分两条 charging 采样）。
 *
 * 期望值：
 * - 30 天 × 18 km = 540 km；30 天 × 3% = 90% 行驶 SOC 下降
 * - 6 次充电 × 10% = 60% SOC 上升
 *
 * 这里不再断言 kWh：本地没有充电枪计量，SOC × 电池容量不是可对账的电量。
 */
class HistoryConservationTest {

    private val vin = "VIN-CONSERVATION"
    private val dayMs = 86_400_000L
    private val hourMs = 3_600_000L
    private val now = 1_600_000_000_000L

    @Test
    fun `充电会话与 SOC 上升量对账`() {
        val snapshot = HistoryAggregator.aggregate(fixture(), days = 30, nowMs = now)

        assertEquals(6, snapshot.sessions.size)
        assertEquals(60.0, snapshot.sessions.sumOf { it.gainSoc }, 1e-6)
        // 每条会话的 gainSoc 都是 +10%，没有电量字段可被误当计量。
        snapshot.sessions.forEach { session ->
            assertEquals(10.0, session.gainSoc, 1e-6)
        }
    }

    @Test
    fun `two charging blocks separated by a stationary drop stay separate sessions`() {
        val minMs = 60_000L
        val base = now - 10L * dayMs
        val samples = listOf(
            sample(base, 30.0, null, charging = true),
            sample(base + 10 * minMs, 40.0, null, charging = true),
            // 静止采样，SOC 回落 5%：上一次充电已结束，不能与后面的充电合并。
            sample(base + 60 * minMs, 35.0, null, charging = false),
            sample(base + 120 * minMs, 45.0, null, charging = true),
            sample(base + 130 * minMs, 55.0, null, charging = true),
        )

        val snapshot = HistoryAggregator.aggregate(samples, days = 30, nowMs = now)
        val sessions = snapshot.sessions.sortedBy { it.startMs }

        assertEquals(2, sessions.size)
        val first = sessions[0]
        val second = sessions[1]
        // 每段时长只计自己的连续充电段；中间空档不算进任何一次充电。
        assertEquals(base, first.startMs)
        assertEquals(base + 10 * minMs, first.endMs)
        assertEquals(10 * minMs, first.durationMs)
        assertEquals(base + 120 * minMs, second.startMs)
        assertEquals(base + 130 * minMs, second.endMs)
        assertEquals(10 * minMs, second.durationMs)
        assertTrue("两段之间的空档不能被算进上一段时长", first.endMs <= second.startMs)
    }

    @Test
    fun `里程表差值与快照里程对账`() {
        val samples = fixture()
        val snapshot = HistoryAggregator.aggregate(samples, days = 30, nowMs = now)

        val odometer = samples.mapNotNull { it.odometerKm }
        val expected = odometer.last() - odometer.first()
        assertEquals(540.0, expected, 1e-6)
        assertEquals(expected, snapshot.mileageKm!!, expected * 0.03)
    }

    @Test
    fun `窗口隔离_数据窗口只影响列表_充电周期仍看30天`() {
        val samples = fixture()
        val snapshot = HistoryAggregator.aggregate(samples, days = 7, nowMs = now)

        // 7 天内只有第 24、29 天两次充电
        assertEquals(2, snapshot.sessions.size)
        // 7 天 × 18 km；数据页不再重建 Trip，里程仍由里程表首末差直接给出
        assertEquals(126.0, snapshot.mileageKm!!, 126.0 * 0.03)
        // “自上次充电以来”固定 30 天窗口，7 天窗口下也必须有值
        assertNotNull(snapshot.sinceCharge)
        assertTrue(snapshot.sinceCharge!!.distanceKm!! >= 0.0)
    }

    @Test
    fun `查询窗口取数据窗口与充电周期中更宽者`() {
        // 7 天：30 天充电周期更宽，取 30 天前
        assertEquals(now - 30 * dayMs, HistoryAggregator.queryFrom(days = 7, nowMs = now))
        // 30 天：数据窗口再往前留 12 小时会话回看余量
        assertEquals(now - 30 * dayMs - 12 * hourMs, HistoryAggregator.queryFrom(days = 30, nowMs = now))
        // 60 天：数据窗口更宽，60 天 + 12 小时
        assertEquals(
            now - 60 * dayMs - 12 * hourMs,
            HistoryAggregator.queryFrom(days = 60, nowMs = now),
        )
    }

    // ------------------------------------------------------------------ fixture

    /**
     * 30 天样本：每天 07:00 出发，三段各 6 km / SOC -1%；12:00 静止；
     * 每 5 天在 23:00 充电 +10%（两条 charging 采样 + 一条结束采样）。
     */
    private fun fixture(): List<Sample> {
        val out = ArrayList<Sample>()
        var soc = 80.0
        var odo = 5_000.0
        val tenMin = 10 * 60_000L

        for (day in 0 until 30) {
            val base = now - (30 - day) * dayMs
            // 07:00 出发前
            out += sample(base + 7 * hourMs, soc, odo)
            // 三段行驶
            for (leg in 1..3) {
                soc -= 1.0
                odo += 6.0
                out += sample(base + 7 * hourMs + leg * 10 * 60_000L, soc, odo)
            }
            // 12:00 静止（SOC 与里程都不变）
            out += sample(base + 12 * hourMs, soc, odo)
            // 每 5 天充一次电：+10%，起点 SOC 先记采样、再逐段抬升
            if (day % 5 == 4) {
                out += sample(base + 23 * hourMs, soc, odo, charging = true)
                soc += 5.0
                out += sample(base + 23 * hourMs + tenMin, soc, odo, charging = true)
                soc += 5.0
                out += sample(base + 23 * hourMs + 2 * tenMin, soc, odo, charging = true)
                // 结束后一条非充电采样，让会话正常收尾
                out += sample(base + 23 * hourMs + 3 * tenMin, soc, odo)
            }
        }
        return out.sortedBy { it.atMs }
    }

    private fun sample(
        atMs: Long,
        soc: Double,
        odometerKm: Double?,
        charging: Boolean = false,
    ) = Sample(
        vin = vin,
        atMs = atMs,
        soc = soc,
        charging = charging,
        rangeKm = null,
        odometerKm = odometerKm,
    )
}
