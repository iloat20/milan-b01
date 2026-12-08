package com.milan.b01.control

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-1 / P0-2 仲裁规则：绑定指令的乐观 effect 在 TTL 内不被遥测覆盖；TTL 到期交还遥测。
 *
 * 这里只钉纯时序结论，不碰 Android 与持久化；车机时钟快/慢、指令前快照这些场景
 * 在 app 层用真实镜像再复一遍。
 */
class ControlEffectArbitrationTest {

    private val ttlMs = 60_000L
    private val issuedAt = 10_000L
    private val now = 20_000L

    private fun boundEffect() = ControlEffectArbitration.Effect(
        boundId = 7L,
        issuedAtMs = issuedAt,
        nowMs = now,
        ttlMs = ttlMs,
    )

    @Test
    fun `pre-command snapshot arriving after ack must not cover bound effect`() {
        // 遥测采集早于 issued（指令前快照，ack 之后才到）：不得覆盖。
        val telemetry = ControlEffectArbitration.Telemetry(dataAtMs = 1_000L, sameVin = true)
        assertFalse(ControlEffectArbitration.telemetryWins(boundEffect(), telemetry))
    }

    @Test
    fun `telemetry captured after issued but before execution must not cover bound effect`() {
        // 车尚未执行（唤醒中，30s 才 ack）：采集时间晚于 issued，但仍不能盖掉 effect。
        // 这是现在回跳的主因。
        val telemetry = ControlEffectArbitration.Telemetry(dataAtMs = 15_000L, sameVin = true)
        assertFalse(ControlEffectArbitration.telemetryWins(boundEffect(), telemetry))
    }

    @Test
    fun `fast car clock five minutes ahead must not expire bound effect`() {
        // 采集时间比本机晚 5 分钟；锁定期内不参与采集时间比较，不能误判过期。
        val telemetry = ControlEffectArbitration.Telemetry(dataAtMs = issuedAt + 5 * 60_000L, sameVin = true)
        assertFalse(ControlEffectArbitration.telemetryWins(boundEffect(), telemetry))
    }

    @Test
    fun `slow car clock five minutes behind must not expire bound effect`() {
        val telemetry = ControlEffectArbitration.Telemetry(dataAtMs = issuedAt - 5 * 60_000L, sameVin = true)
        assertFalse(ControlEffectArbitration.telemetryWins(boundEffect(), telemetry))
    }

    @Test
    fun `effect exactly at ttl boundary is still fresh`() {
        val atTtl = boundEffect().copy(nowMs = issuedAt + ttlMs)
        assertFalse(
            ControlEffectArbitration.telemetryWins(
                atTtl,
                ControlEffectArbitration.Telemetry(dataAtMs = 15_000L, sameVin = true),
            ),
        )
    }

    @Test
    fun `effect exactly at issue time is fresh`() {
        val atIssue = boundEffect().copy(nowMs = issuedAt)
        assertFalse(
            ControlEffectArbitration.telemetryWins(
                atIssue,
                ControlEffectArbitration.Telemetry(dataAtMs = 15_000L, sameVin = true),
            ),
        )
    }

    @Test
    fun `bound effect without issued anchor is not fresh`() {
        val noAnchor = boundEffect().copy(issuedAtMs = 0L)
        assertTrue(
            ControlEffectArbitration.telemetryWins(
                noAnchor,
                ControlEffectArbitration.Telemetry(dataAtMs = 15_000L, sameVin = true),
            ),
        )
    }

    @Test
    fun `legacy effect at exact telemetry timestamp keeps effect`() {
        val legacy = ControlEffectArbitration.Effect(
            boundId = 0L,
            issuedAtMs = 2_000L,
            nowMs = now,
            ttlMs = ttlMs,
        )
        assertFalse(
            ControlEffectArbitration.telemetryWins(
                legacy,
                ControlEffectArbitration.Telemetry(dataAtMs = 2_000L, sameVin = true),
            ),
        )
    }

    @Test
    fun `legacy effect without issued timestamp ignores newer telemetry`() {
        val legacy = ControlEffectArbitration.Effect(
            boundId = 0L,
            issuedAtMs = 0L,
            nowMs = now,
            ttlMs = ttlMs,
        )
        assertFalse(
            ControlEffectArbitration.telemetryWins(
                legacy,
                ControlEffectArbitration.Telemetry(dataAtMs = 3_000L, sameVin = true),
            ),
        )
    }

    @Test
    fun `telemetry wins after TTL expiry hands back real status`() {
        val expired = boundEffect().copy(nowMs = issuedAt + ttlMs + 1L)
        val telemetry = ControlEffectArbitration.Telemetry(dataAtMs = 15_000L, sameVin = true)
        assertTrue(ControlEffectArbitration.telemetryWins(expired, telemetry))
    }

    @Test
    fun `effect from another vin never applies`() {
        val telemetry = ControlEffectArbitration.Telemetry(dataAtMs = 1_000L, sameVin = false)
        assertTrue(ControlEffectArbitration.telemetryWins(boundEffect(), telemetry))
    }

    @Test
    fun `unbound legacy effect keeps old time comparison`() {
        val legacy = ControlEffectArbitration.Effect(
            boundId = 0L,
            issuedAtMs = 2_000L,
            nowMs = now,
            ttlMs = ttlMs,
        )
        // 旧规则：effect 只覆盖不晚于自己的遥测。
        assertFalse(ControlEffectArbitration.telemetryWins(legacy, ControlEffectArbitration.Telemetry(1_000L, true)))
        assertTrue(ControlEffectArbitration.telemetryWins(legacy, ControlEffectArbitration.Telemetry(3_000L, true)))
    }

    @Test
    fun `missing timestamps keep legacy optimistic behavior`() {
        val legacy = ControlEffectArbitration.Effect(0L, 0L, now, ttlMs)
        assertFalse(ControlEffectArbitration.telemetryWins(legacy, ControlEffectArbitration.Telemetry(0L, true)))
    }
}
