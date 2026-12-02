package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 能耗页只统计温控/哨兵，失败事件不进入次数；未确认与已确认分开。 */
class ControlEventSummaryTest {

    private fun event(
        id: Long,
        type: String,
        outcome: String,
        atMs: Long,
    ) = ControlEventView(
        pendingId = id,
        commandType = type,
        energyKind = ControlEnergyKind.of(type),
        outcome = outcome,
        atMs = atMs,
    )

    @Test
    fun `climate and sentry are counted separately by confirmation`() {
        val summary = summarizeControlEvents(
            listOf(
                event(1, "开空调", ControlEventOutcome.CONFIRMED, 1_000L),
                event(2, "极速升温", ControlEventOutcome.CONFIRMED, 2_000L),
                event(3, "关空调", ControlEventOutcome.UNCONFIRMED, 3_000L),
                event(4, "开哨兵", ControlEventOutcome.CONFIRMED, 4_000L),
                event(5, "关哨兵", ControlEventOutcome.UNCONFIRMED, 5_000L),
                event(6, "上锁", ControlEventOutcome.CONFIRMED, 6_000L),
                event(7, "开空调", ControlEventOutcome.FAILED, 7_000L),
            ),
        )

        assertEquals(2, summary.climateConfirmed)
        assertEquals(1, summary.climateUnconfirmed)
        assertEquals(1, summary.sentryConfirmed)
        assertEquals(1, summary.sentryUnconfirmed)
        assertEquals(3, summary.climateTotal)
        assertEquals(2, summary.sentryTotal)
        assertEquals(3, summary.confirmedTotal)
        assertEquals(2, summary.unconfirmedTotal)
        assertEquals(5_000L, summary.lastAtMs)
        assertTrue(summary.hasAny)
    }

    @Test
    fun `failed-only operations do not create a card`() {
        val summary = summarizeControlEvents(
            listOf(event(1, "开空调", ControlEventOutcome.FAILED, 1_000L)),
        )

        assertEquals(0, summary.total)
        assertFalse(summary.hasAny)
    }

    @Test
    fun `unknown command is not attributed to energy`() {
        val summary = summarizeControlEvents(
            listOf(event(1, "上锁", ControlEventOutcome.CONFIRMED, 1_000L)),
        )

        assertEquals(0, summary.total)
    }

    @Test
    fun `air conditioning labels count as climate`() {
        assertEquals(ControlEnergyKind.CLIMATE, ControlEnergyKind.of("设定空调 22°C 3 档 制冷"))
        assertEquals(ControlEnergyKind.CLIMATE, ControlEnergyKind.of("极速通风"))
        assertEquals(ControlEnergyKind.OTHER, ControlEnergyKind.of("车窗通风"))
    }

    @Test
    fun `defrost and air purge are climate not other`() {
        val summary = summarizeControlEvents(
            listOf(
                event(1, "前挡除霜", ControlEventOutcome.CONFIRMED, 1_000L),
                event(2, "换气除味", ControlEventOutcome.UNCONFIRMED, 2_000L),
            ),
        )

        assertEquals(ControlEnergyKind.CLIMATE, ControlEnergyKind.of("前挡除霜"))
        assertEquals(ControlEnergyKind.CLIMATE, ControlEnergyKind.of("换气除味"))
        assertEquals(1, summary.climateConfirmed)
        assertEquals(1, summary.climateUnconfirmed)
        assertEquals(2, summary.climateTotal)
    }
}
