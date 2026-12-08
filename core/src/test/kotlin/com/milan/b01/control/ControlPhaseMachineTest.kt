package com.milan.b01.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 控车相位内核的迁移矩阵。
 *
 * 这些用例不碰 Android、不碰 SharedPreferences，只枚举“旧状态 + 事件 → 新状态/指令”，
 * 所以能把旧实现里靠人读代码才能确认的边角（迟到 id、另一条 WAITING、effect 归属）
 * 变成可重复执行的断言。
 */
class ControlPhaseMachineTest {

    @Test
    fun `queue 只保留已排队并清掉执行中与文案`() {
        val before = facts(
            state = ControlPhaseState(
                running = RunningPhase("上锁", 100),
                message = "上一次失败",
                failed = true,
            ),
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Queue("解锁", nowMs = 1_000, ttlMs = 120_000),
        )

        assertEquals(QueuedPhase("解锁", 1_000, 121_000), after.state.queued)
        assertNull(after.state.running)
        assertNull(after.state.message)
        assertTrue("queue 不负责清 failed 标志", after.state.failed)
        assertEquals(EffectDirective.Clear, after.effect)
        assertEquals(VerificationDirective.Clear, after.verification)
    }

    @Test
    fun `queue 遇到另一条 WAITING 时保留待确认`() {
        val before = facts(
            verifyLabel = "上锁",
            verifyWaiting = true,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Queue("解锁", nowMs = 1_000, ttlMs = 1_000),
        )

        assertEquals(VerificationDirective.Keep, after.verification)
    }

    @Test
    fun `queue 遇到同一条 WAITING 时清掉待确认`() {
        val before = facts(verifyLabel = "解锁", verifyWaiting = true)

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Queue("解锁", nowMs = 1_000, ttlMs = 1_000),
        )

        assertEquals(VerificationDirective.Clear, after.verification)
    }

    @Test
    fun `queue 被更新的 active id 挡住时不产生迁移`() {
        val before = facts(activeId = 22L, pendingId = 11L)

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Queue("解锁", nowMs = 1_000, ttlMs = 1_000),
        )

        assertEquals(ControlPhaseTransition(before.state), after)
    }

    @Test
    fun `begin 把已排队升级为执行中并翻面`() {
        val before = facts(state = ControlPhaseState(queued = QueuedPhase("解锁", 100, 1_000)))

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Begin("解锁", nowMs = 2_000, hasDisplayEffect = true),
        )

        assertNull(after.state.queued)
        assertEquals(RunningPhase("解锁", 2_000), after.state.running)
        assertEquals(EffectDirective.Set("解锁", 2_000), after.effect)
    }

    @Test
    fun `begin 对没有可展示目标态的指令只清旧 effect`() {
        val after = ControlPhaseMachine.reduce(
            facts(),
            ControlPhaseEvent.Begin("鸣笛", nowMs = 2_000, hasDisplayEffect = false),
        )

        assertEquals(EffectDirective.Clear, after.effect)
        assertEquals(RunningPhase("鸣笛", 2_000), after.state.running)
    }

    @Test
    fun `preview 只改 effect 不动相位`() {
        val before = facts(state = ControlPhaseState(queued = QueuedPhase("解锁", 100, 1_000)))

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Preview("解锁", nowMs = 500, hasDisplayEffect = true),
        )

        assertEquals(before.state, after.state)
        assertEquals(EffectDirective.Set("解锁", 500), after.effect)
    }

    @Test
    fun `preview 对无目标态指令是空操作`() {
        val before = facts()

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Preview("鸣笛", nowMs = 500, hasDisplayEffect = false),
        )

        assertEquals(ControlPhaseTransition(before.state), after)
    }

    @Test
    fun `finish 成功清掉相位但保留 effect`() {
        val before = facts(state = ControlPhaseState(running = RunningPhase("解锁", 100)))

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Finish(message = null, failed = false),
        )

        assertEquals(ControlPhaseState(), after.state)
        assertEquals(EffectDirective.Keep, after.effect)
    }

    @Test
    fun `finish 失败撤掉属于本条指令的 effect`() {
        val before = facts(
            state = ControlPhaseState(running = RunningPhase("解锁", 100)),
            pendingId = 7L,
            effectLabel = "解锁",
            effectVin = "VIN-A",
            effectId = 7L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Finish(message = "下发失败", failed = true),
        )

        assertEquals(ControlPhaseState(message = "下发失败", failed = true), after.state)
        assertEquals(EffectDirective.Clear, after.effect)
    }

    @Test
    fun `finish 失败不撤另一台车的 effect`() {
        val before = facts(
            pendingId = 7L,
            effectLabel = "解锁",
            effectVin = "VIN-B",
            effectId = 7L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Finish(message = "下发失败", failed = true),
        )

        assertEquals(EffectDirective.Keep, after.effect)
    }

    @Test
    fun `迟到的 finish 不能清新指令的相位`() {
        val before = facts(
            state = ControlPhaseState(queued = QueuedPhase("上锁", 100, 1_000)),
            activeId = 22L,
            pendingId = 11L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Finish(message = "旧回执", failed = true),
        )

        assertEquals(ControlPhaseTransition(before.state), after)
    }

    @Test
    fun `uncertain 清掉在途相位并写入待裁决`() {
        val before = facts(
            state = ControlPhaseState(
                queued = QueuedPhase("解锁", 100, 1_000),
                message = "旧文案",
                failed = true,
            ),
            pendingId = 7L,
            effectLabel = "解锁",
            effectVin = "VIN-A",
            effectId = 7L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Uncertain("解锁", nowMs = 3_000),
        )

        assertNull(after.state.queued)
        assertNull(after.state.message)
        assertTrue(!after.state.failed)
        assertEquals(UncertainPhase("解锁", 3_000), after.state.uncertain)
        assertEquals(EffectDirective.Clear, after.effect)
    }

    @Test
    fun `resolve 只撤待裁决`() {
        val before = facts(
            state = ControlPhaseState(
                uncertain = UncertainPhase("解锁", 100),
                message = "保留",
                failed = true,
            ),
        )

        val after = ControlPhaseMachine.reduce(before, ControlPhaseEvent.ResolveUncertain)

        assertNull(after.state.uncertain)
        assertEquals("保留", after.state.message)
        assertTrue(after.state.failed)
    }

    @Test
    fun `clearMessage 只清文案`() {
        val before = facts(state = ControlPhaseState(message = "失败", failed = true))

        val after = ControlPhaseMachine.reduce(before, ControlPhaseEvent.ClearMessage)

        assertNull(after.state.message)
        assertTrue(!after.state.failed)
    }

    @Test
    fun `sentUnconfirmed 为同一条锁存动作续期 effect`() {
        val before = facts(
            state = ControlPhaseState(running = RunningPhase("解锁", 100)),
            pendingId = 7L,
            effectLabel = "解锁",
            effectVin = "VIN-A",
            effectId = 7L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.SentUnconfirmed(
                label = "解锁",
                reason = "NO_CONFIRMATION",
                nowMs = 4_000,
                hasDisplayEffect = true,
            ),
        )

        assertEquals(ControlPhaseState(), after.state)
        assertEquals(EffectDirective.Renew(4_000), after.effect)
        assertEquals(
            VerificationDirective.SetWaiting("解锁", "NO_CONFIRMATION", 4_000),
            after.verification,
        )
    }

    @Test
    fun `sentUnconfirmed 不拿上一条指令的 effect 冒充本次`() {
        val before = facts(
            pendingId = 7L,
            effectLabel = "上锁",
            effectVin = "VIN-A",
            effectId = 6L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.SentUnconfirmed("解锁", "NO_CONFIRMATION", 4_000, true),
        )

        assertEquals(EffectDirective.Keep, after.effect)
    }

    @Test
    fun `sentUnconfirmed 遇到另一条 WAITING 时只进附加集合`() {
        val before = facts(
            state = ControlPhaseState(running = RunningPhase("上锁", 100)),
            pendingId = 7L,
            verifyLabel = "解锁",
            verifyWaiting = true,
            verifyExtra = emptySet(),
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.SentUnconfirmed("上锁", "NO_CONFIRMATION", 4_000, true),
        )

        assertEquals(ControlPhaseState(), after.state)
        assertEquals(VerificationDirective.AddExtra("上锁"), after.verification)
    }

    @Test
    fun `succeed 只写 effect 不改变相位`() {
        val before = facts(state = ControlPhaseState(running = RunningPhase("解锁", 100)))

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Succeed("解锁", nowMs = 5_000),
        )

        assertEquals(before.state, after.state)
        assertEquals(EffectDirective.Set("解锁", 5_000), after.effect)
    }

    @Test
    fun `succeed 被更新的 active id 挡住时不产生迁移`() {
        val before = facts(activeId = 9L, pendingId = 8L)

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Succeed("解锁", nowMs = 5_000),
        )

        assertEquals(ControlPhaseTransition(before.state), after)
    }

    @Test
    fun `settled success clears phases and keeps target effect anchored to issuedAtMs`() {
        val before = facts(state = ControlPhaseState(running = RunningPhase("上锁", 100)))

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Settled(
                message = null,
                failed = false,
                effectLabel = "上锁",
                issuedAtMs = 900L,
                nowMs = 5_000L,
            ),
        )

        assertEquals(ControlPhaseState(), after.state)
        assertEquals(EffectDirective.Set("上锁", 900L), after.effect)
    }

    @Test
    fun `settled failure clears the matching effect`() {
        val before = facts(
            state = ControlPhaseState(running = RunningPhase("解锁", 100)),
            pendingId = 7L,
            effectLabel = "解锁",
            effectVin = "VIN-A",
            effectId = 7L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Settled(
                message = "下发失败",
                failed = true,
                effectLabel = null,
                issuedAtMs = 900L,
                nowMs = 5_000L,
            ),
        )

        assertEquals(ControlPhaseState(message = "下发失败", failed = true), after.state)
        assertEquals(EffectDirective.Clear, after.effect)
    }

    @Test
    fun `settled stale id cannot clear the fresh command`() {
        val before = facts(
            state = ControlPhaseState(queued = QueuedPhase("上锁", 100, 1_000)),
            activeId = 22L,
            pendingId = 11L,
        )

        val after = ControlPhaseMachine.reduce(
            before,
            ControlPhaseEvent.Settled(null, true, null, 900L, 5_000L),
        )

        assertEquals(ControlPhaseTransition(before.state), after)
    }

    private fun facts(
        state: ControlPhaseState = ControlPhaseState(),
        vin: String = "VIN-A",
        pendingId: Long? = null,
        activeId: Long = 0L,
        effectLabel: String? = null,
        effectVin: String? = null,
        effectId: Long = 0L,
        verifyLabel: String? = null,
        verifyWaiting: Boolean = false,
        verifyExtra: Set<String> = emptySet(),
    ) = ControlPhaseFacts(
        state = state,
        vin = vin,
        pendingId = pendingId,
        activeId = activeId,
        effectLabel = effectLabel,
        effectVin = effectVin,
        effectId = effectId,
        verifyLabel = verifyLabel,
        verifyWaiting = verifyWaiting,
        verifyExtra = verifyExtra,
    )
}
