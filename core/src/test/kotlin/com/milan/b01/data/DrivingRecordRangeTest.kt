package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 能耗接口的时间窗口必须按自然日/自然周切。
 *
 * 线上真的踩过：拿 `now - 7 天` 当"近 7 天"，折线第一天的里程只算半天；
 * 拿最近 7 天当"上周"，本周的数据会混进上周的构成里。
 */
class DrivingRecordRangeTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private fun at(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `近 7 天从含今天在内的 7 个自然日前的 0 点开始`() {
        val now = at(2026, 11, 17, 10, 0)
        val range = DrivingRecordRange.recentMileage(now, zone)

        // 11/17 往前 6 天 = 11/11，含今天正好 7 个自然日；不是精确 168 小时。
        assertEquals(at(2026, 11, 11), range.beginMs)
        assertEquals(now, range.endMs)
        assertNotEquals(now - 7L * 24 * 60 * 60 * 1000, range.beginMs)
    }

    @Test
    fun `上周是上周一 0 点到上周日 23_59_59`() {
        val now = at(2026, 11, 17, 10, 0)
        val range = DrivingRecordRange.previousWeek(now, zone)

        assertEquals(at(2026, 11, 9) / 1000, range.beginSeconds)
        assertEquals(at(2026, 11, 16) / 1000 - 1, range.endSeconds)
    }

    @Test
    fun `周一凌晨仍然算本周_上周保持不变`() {
        // 2026-11-16 是周一：00:30 时"本周"刚开始，上周应仍是 11-09…11-15。
        val now = at(2026, 11, 16, 0, 30)
        val range = DrivingRecordRange.previousWeek(now, zone)

        assertEquals(at(2026, 11, 9) / 1000, range.beginSeconds)
        assertEquals(at(2026, 11, 16) / 1000 - 1, range.endSeconds)
    }

    @Test
    fun `周日晚上仍然算本周_不会提前滚到上周`() {
        val now = at(2026, 11, 22, 23, 59)
        val range = DrivingRecordRange.previousWeek(now, zone)

        assertEquals(at(2026, 11, 9) / 1000, range.beginSeconds)
        assertEquals(at(2026, 11, 16) / 1000 - 1, range.endSeconds)
    }
}
