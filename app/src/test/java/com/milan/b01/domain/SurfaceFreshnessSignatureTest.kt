package com.milan.b01.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 小组件顶部时间戳只在**显示文本**变化时才触发重画。
 *
 * 首页 30 秒一轮，原始毫秒每次都变；如果直接进指纹，等于每轮重建 RemoteViews。
 * 这里钉住分钟分桶与"控车/车况"前缀切换，防止以后又把节流退化成全量刷新，
 * 或反过来漏掉真正可见的时间变化。
 */
class SurfaceFreshnessSignatureTest {

    @Test
    fun `同一分钟内的采集时间变化不触发重画`() {
        // 取一个整分钟边界，+10s 仍落在同一分钟桶。
        val minuteStart = 1_700_000_040_000L
        val base = SurfaceFreshnessSignature.of(
            updatedAtMs = minuteStart,
            lastControlAtMs = 0L,
        )
        val sameMinute = SurfaceFreshnessSignature.of(
            updatedAtMs = minuteStart + 10_000L,
            lastControlAtMs = 0L,
        )
        assertEquals(base, sameMinute)
    }

    @Test
    fun `跨分钟必须触发重画`() {
        val minuteStart = 1_700_000_040_000L
        val before = SurfaceFreshnessSignature.of(minuteStart + 59_999L, 0L)
        val after = SurfaceFreshnessSignature.of(minuteStart + 60_000L, 0L)
        assertNotEquals(before, after)
    }

    @Test
    fun `控车时间更晚时显示控车前缀`() {
        val signature = SurfaceFreshnessSignature.of(
            updatedAtMs = 1_700_000_010_000L,
            lastControlAtMs = 1_700_000_020_000L,
        )
        assertEquals("control:${1_700_000_020_000L / 60_000L}", signature)
    }

    @Test
    fun `时间相同按车况前缀`() {
        val at = 1_700_000_020_000L
        assertEquals("status:${at / 60_000L}", SurfaceFreshnessSignature.of(at, at))
    }

    @Test
    fun `没有时间戳时返回占位`() {
        assertEquals("-", SurfaceFreshnessSignature.of(0L, 0L))
    }
}
