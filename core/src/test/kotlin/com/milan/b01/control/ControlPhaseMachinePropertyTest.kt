package com.milan.b01.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 控车相位内核的性质测试。
 *
 * 不是枚举页面文案，而是对“任意旧事实 + 任意事件”检查一组局部不变量：
 * 迟到 id 必须完全 no-op、预览/成功不得改相位、队列与执行中互斥、
 * effect 只能由匹配的指令清除/续期、待确认槽位不能被第二条顶掉。
 *
 * 生成器只构造合法形状的事实（queue.until >= queue.since），避免把测试
 * 变成“任意垃圾输入都要有业务含义”；这组性质覆盖的是生产里真正会出现的组合。
 */
class ControlPhaseMachinePropertyTest {

    private val labels = listOf("解锁", "上锁", "开空调")
    private val messages = listOf(null, "失败原因", "已发送")
    private val ids = listOf(null, 0L, 1L, 2L, 3L)

    @Test
    fun `local invariants hold for randomized facts and events`() {
        repeat(40) { seed ->
            val random = Random(seed)
            repeat(500) {
                val facts = randomFacts(random)
                val event = randomEvent(random)
                val before = facts
                val after = ControlPhaseMachine.reduce(facts, event)

                assertStaleWritesAreNoOp(before, event, after)
                assertStateShape(before, event, after)
                assertEffectDirective(before, event, after)
                assertVerificationDirective(before, event, after)
            }
        }
    }

    private fun assertStaleWritesAreNoOp(
        before: ControlPhaseFacts,
        event: ControlPhaseEvent,
        after: ControlPhaseTransition,
    ) {
        val id = before.pendingId
        val stale = id != null && id > 0L && before.activeId > 0L && id < before.activeId
        if (!stale) return
        val writeEvent = event is ControlPhaseEvent.Queue ||
            event is ControlPhaseEvent.Preview ||
            event is ControlPhaseEvent.Begin ||
            event is ControlPhaseEvent.Uncertain ||
            event is ControlPhaseEvent.SentUnconfirmed ||
            event is ControlPhaseEvent.Succeed
        val clearEvent = event is ControlPhaseEvent.Finish
        if (writeEvent || clearEvent) {
            assertEquals("迟到 id 必须完全 no-op: $event", before.state, after.state)
            assertEquals(EffectDirective.Keep, after.effect)
            assertEquals(VerificationDirective.Keep, after.verification)
        }
    }

    private fun assertStateShape(
        before: ControlPhaseFacts,
        event: ControlPhaseEvent,
        after: ControlPhaseTransition,
    ) {
        val state = after.state
        assertTrue("排队与执行中不能并存: $event", state.queued == null || state.running == null)
        state.queued?.let { assertTrue("排队截止不能早于开始", it.untilMs >= it.sinceMs) }

        when (event) {
            is ControlPhaseEvent.Preview -> {
                assertEquals("预览只写 effect，不改相位", before.state, state)
                if (!event.hasDisplayEffect) {
                    assertEquals(EffectDirective.Keep, after.effect)
                }
            }
            is ControlPhaseEvent.Succeed -> {
                assertEquals("成功只写 effect，不改相位", before.state, state)
            }
            is ControlPhaseEvent.ClearMessage -> {
                assertEquals(before.state.copy(message = null, failed = false), state)
                assertEquals(EffectDirective.Keep, after.effect)
                assertEquals(VerificationDirective.Keep, after.verification)
            }
            is ControlPhaseEvent.ResolveUncertain -> {
                assertEquals(before.state.copy(uncertain = null), state)
                assertEquals(EffectDirective.Keep, after.effect)
                assertEquals(VerificationDirective.Keep, after.verification)
            }
            else -> Unit
        }

        if (event is ControlPhaseEvent.Finish && before.canClearFor(event)) {
            assertEquals(null, state.queued)
            assertEquals(null, state.running)
        }
        if ((event is ControlPhaseEvent.Queue || event is ControlPhaseEvent.Begin) &&
            before.canWriteFor(event)
        ) {
            assertEquals(null, state.message)
        }
    }

    private fun assertEffectDirective(
        before: ControlPhaseFacts,
        event: ControlPhaseEvent,
        after: ControlPhaseTransition,
    ) {
        when (event) {
            is ControlPhaseEvent.Queue -> {
                if (before.canWriteFor(event)) assertEquals(EffectDirective.Clear, after.effect)
            }
            is ControlPhaseEvent.Preview -> {
                if (before.canWriteFor(event) && event.hasDisplayEffect) {
                    assertEquals(EffectDirective.Set(event.label, event.nowMs), after.effect)
                }
            }
            is ControlPhaseEvent.Begin -> {
                if (before.canWriteFor(event)) {
                    val expected = if (event.hasDisplayEffect) {
                        EffectDirective.Set(event.label, event.nowMs)
                    } else {
                        EffectDirective.Clear
                    }
                    assertEquals(expected, after.effect)
                }
            }
            is ControlPhaseEvent.Succeed -> {
                if (before.canWriteFor(event)) {
                    assertEquals(EffectDirective.Set(event.label, event.nowMs), after.effect)
                }
            }
            is ControlPhaseEvent.Finish -> {
                if (before.canClearFor(event)) {
                    if (event.failed && before.effectMatchesFor(event)) {
                        assertEquals(EffectDirective.Clear, after.effect)
                    } else if (!event.failed) {
                        assertEquals(EffectDirective.Keep, after.effect)
                    }
                }
            }
            is ControlPhaseEvent.Uncertain -> {
                if (before.canWriteFor(event)) {
                    val expected = if (before.effectMatchesFor(event)) {
                        EffectDirective.Clear
                    } else {
                        EffectDirective.Keep
                    }
                    assertEquals(expected, after.effect)
                }
            }
            is ControlPhaseEvent.SentUnconfirmed -> {
                if (!before.canWriteFor(event)) return
                val anotherWaiting = before.verifyLabel != null &&
                    before.verifyLabel != event.label &&
                    before.verifyWaiting
                val expected = if (anotherWaiting) {
                    if (before.effectMatchesFor(event)) EffectDirective.Clear else EffectDirective.Keep
                } else {
                    when {
                        before.effectLabel == event.label &&
                            event.hasDisplayEffect &&
                            before.effectMatchesFor(event) -> EffectDirective.Renew(event.nowMs)
                        before.effectMatchesFor(event) -> EffectDirective.Clear
                        else -> EffectDirective.Keep
                    }
                }
                assertEquals(expected, after.effect)
            }
            else -> Unit
        }
    }

    private fun assertVerificationDirective(
        before: ControlPhaseFacts,
        event: ControlPhaseEvent,
        after: ControlPhaseTransition,
    ) {
        when (event) {
            is ControlPhaseEvent.SentUnconfirmed -> {
                if (!before.canWriteFor(event)) return
                val anotherWaiting = before.verifyLabel != null &&
                    before.verifyLabel != event.label &&
                    before.verifyWaiting
                if (anotherWaiting) {
                    assertEquals(VerificationDirective.AddExtra(event.label), after.verification)
                } else {
                    assertEquals(
                        VerificationDirective.SetWaiting(event.label, event.reason, event.nowMs),
                        after.verification,
                    )
                }
            }
            is ControlPhaseEvent.Queue, is ControlPhaseEvent.Begin, is ControlPhaseEvent.Uncertain -> {
                if (!before.canWriteFor(event)) return
                val expected = if (before.verifyLabel != null &&
                    before.verifyLabel != event.label() &&
                    before.verifyWaiting
                ) {
                    VerificationDirective.Keep
                } else {
                    VerificationDirective.Clear
                }
                assertEquals(expected, after.verification)
            }
            else -> Unit
        }
    }

    private fun randomFacts(random: Random): ControlPhaseFacts {
        val state = ControlPhaseState(
            queued = if (random.nextBoolean()) {
                val since = random.nextLong(0, 5)
                QueuedPhase(randomLabel(random), since, since + random.nextLong(0, 5))
            } else {
                null
            },
            running = if (random.nextBoolean()) {
                RunningPhase(randomLabel(random), random.nextLong(0, 5))
            } else {
                null
            },
            uncertain = if (random.nextBoolean()) {
                UncertainPhase(randomLabel(random), random.nextLong(0, 5))
            } else {
                null
            },
            message = messages.random(random),
            failed = random.nextBoolean(),
        ).let { if (it.queued != null && it.running != null) it.copy(running = null) else it }

        return ControlPhaseFacts(
            state = state,
            vin = "VIN-A",
            pendingId = ids.random(random),
            activeId = ids.filterNotNull().random(random),
            effectLabel = listOf(null, "解锁", "上锁").random(random),
            effectVin = listOf(null, "VIN-A", "VIN-B").random(random),
            effectId = ids.filterNotNull().random(random),
            verifyLabel = listOf(null, "解锁", "上锁").random(random),
            verifyWaiting = random.nextBoolean(),
            verifyExtra = listOf("解锁", "上锁").filter { random.nextBoolean() }.toSet(),
        )
    }

    private fun randomEvent(random: Random): ControlPhaseEvent {
        val label = randomLabel(random)
        val now = random.nextLong(0, 5)
        return when (random.nextInt(9)) {
            0 -> ControlPhaseEvent.Queue(label, now, random.nextLong(0, 5))
            1 -> ControlPhaseEvent.Preview(label, now, random.nextBoolean())
            2 -> ControlPhaseEvent.Begin(label, now, random.nextBoolean())
            3 -> ControlPhaseEvent.Finish(messages.random(random), random.nextBoolean())
            4 -> ControlPhaseEvent.ClearMessage
            5 -> ControlPhaseEvent.Uncertain(label, now)
            6 -> ControlPhaseEvent.ResolveUncertain
            7 -> ControlPhaseEvent.SentUnconfirmed(label, "未回报", now, random.nextBoolean())
            else -> ControlPhaseEvent.Succeed(label, now)
        }
    }

    private fun randomLabel(random: Random): String = labels.random(random)

    private fun ControlPhaseEvent.label(): String? = when (this) {
        is ControlPhaseEvent.Queue -> label
        is ControlPhaseEvent.Preview -> label
        is ControlPhaseEvent.Begin -> label
        is ControlPhaseEvent.Uncertain -> label
        is ControlPhaseEvent.SentUnconfirmed -> label
        is ControlPhaseEvent.Succeed -> label
        else -> null
    }

    private fun ControlPhaseFacts.canWriteFor(event: ControlPhaseEvent): Boolean {
        val id = event.fixedPendingId(this)
        if (id == null || id <= 0L) return true
        return activeId == 0L || id >= activeId
    }

    private fun ControlPhaseFacts.canClearFor(event: ControlPhaseEvent): Boolean {
        val id = event.fixedPendingId(this)
        if (id == null || id <= 0L) return true
        return activeId == 0L || activeId == id
    }

    private fun ControlPhaseFacts.effectMatchesFor(event: ControlPhaseEvent): Boolean {
        val effectVinValue = effectVin.orEmpty()
        if (effectVinValue.isNotBlank() && effectVinValue != vin) return false
        val id = event.fixedPendingId(this) ?: return true
        if (id <= 0L) return true
        return effectId == 0L || effectId == id
    }

    /** 生产事件不携带 pendingId；测试用 facts.pendingId 作为“本次事件的行 id”。 */
    private fun ControlPhaseEvent.fixedPendingId(facts: ControlPhaseFacts): Long? =
        if (this is ControlPhaseEvent.ClearMessage || this is ControlPhaseEvent.ResolveUncertain) {
            null
        } else {
            facts.pendingId
        }
}
