package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 能耗接口的时间窗口必须按自然日切。
 *
 * 线上真的踩过：拿 `now - 7 天` 当"近 7 天"，折线第一天的里程只算半天。
 */
class DrivingRecordRangeTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private fun at(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0) = ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `近 7 天从含今天在内的 7 个自然日前的 0 点开始`() {
        val now = at(2026, 11, 17, 10, 0)
        val range = DrivingRecordRange.recentMileage(now, zone)

        // 11/17 往前 6 天 = 11/11，含今天正好 7 个自然日；不是精确 168 小时。
        assertEquals(at(2026, 11, 11), range.beginMs)
        assertEquals(now, range.endMs)
        assertNotEquals(now - 7L * 24 * 60 * 60 * 1000, range.beginMs)
    }
}
