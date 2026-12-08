package com.milan.b01.control

import org.junit.Test

/**
 * 控车相位内核的有界穷举检查。
 *
 * 抽象宇宙（不是生产全量字符串/时间，而是所有形状）：
 * - queued: null + A/B × 3 个合法 (since, until)
 * - running / uncertain: null + A/B × 0/1
 * - message: null / "m"；failed: false / true
 * - pendingId: null/0/1/2；activeId: 0/1/2
 * - effectLabel: null/A/B；effectVin: null/V；effectId: 0/1
 * - verifyLabel: null/A/B；waiting: false/true；extra: {}/A
 *
 * 状态 84 × 事实 1,728 × 事件 46 = 6,676,992 个转移。这里只检查与业务无关的
 * 形状不变量：互斥、时间单调、迟到 id no-op、Preview/Succeed 不改相位、
 * Queue/Uncertain/SentUnconfirmed 的清理边界。更细的 effect/verification
 * 归属由 [ControlPhaseMachinePropertyTest] 的随机性质覆盖。
 */
class ControlPhaseMachineModelCheckTest {

    @Test
    fun `all abstract transitions preserve shape invariants`() {
        var transitions = 0L
        for (state in states()) {
            for (pendingId in listOf(null, 0L, 1L, 2L)) {
                for (activeId in listOf(0L, 1L, 2L)) {
                    for (effectLabel in listOf(null, "A", "B")) {
                        for (effectVin in listOf(null, "V")) {
                            for (effectId in listOf(0L, 1L)) {
                                for (verifyLabel in listOf(null, "A", "B")) {
                                    for (waiting in listOf(false, true)) {
                                        for (extra in listOf(emptySet(), setOf("A"))) {
                                            val facts = ControlPhaseFacts(
                                                state = state,
                                                vin = "V",
                                                pendingId = pendingId,
                                                activeId = activeId,
                                                effectLabel = effectLabel,
                                                effectVin = effectVin,
                                                effectId = effectId,
                                                verifyLabel = verifyLabel,
                                                verifyWaiting = waiting,
                                                verifyExtra = extra,
                                            )
                                            for (event in events()) {
                                                checkTransition(facts, event)
                                                transitions++
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        check(transitions > 6_000_000L) { "穷举规模异常: $transitions" }
    }

    private fun checkTransition(facts: ControlPhaseFacts, event: ControlPhaseEvent) {
        val before = facts.state
        val after = ControlPhaseMachine.reduce(facts, event).state
        val where = "facts=$facts event=$event"

        if (after.queued != null && after.running != null) {
            error("queued 与 running 并存: $where")
        }
        after.queued?.let {
            if (it.untilMs < it.sinceMs) error("queued 截止早于开始: $where")
        }

        val stale = facts.pendingId != null &&
            facts.pendingId > 0L &&
            facts.activeId > 0L &&
            facts.pendingId < facts.activeId
        if (stale && event.writesOrClears()) {
            if (after != before) error("迟到 id 改变了 state: $where")
        }

        when (event) {
            is ControlPhaseEvent.Preview, is ControlPhaseEvent.Succeed -> {
                if (after != before) error("Preview/Succeed 改了 state: $where")
            }
            is ControlPhaseEvent.ClearMessage -> {
                if (after != before.copy(message = null, failed = false)) {
                    error("ClearMessage 清理范围错误: $where")
                }
            }
            is ControlPhaseEvent.ResolveUncertain -> {
                if (after != before.copy(uncertain = null)) {
                    error("ResolveUncertain 清理范围错误: $where")
                }
            }
            else -> Unit
        }

        if (event is ControlPhaseEvent.Finish && facts.canClearFor(event)) {
            if (after.queued != null || after.running != null) {
                error("Finish 可清时仍留 queued/running: $where")
            }
        }
        if (event is ControlPhaseEvent.Queue && facts.canWriteFor(event)) {
            if (after.running != null) error("Queue 后仍 running: $where")
        }
        if (event is ControlPhaseEvent.Begin && facts.canWriteFor(event)) {
            if (after.queued != null) error("Begin 后仍 queued: $where")
            if (after.running?.label != event.label) error("Begin 未写 running: $where")
        }
        if (event is ControlPhaseEvent.Uncertain && facts.canWriteFor(event)) {
            if (after.queued != null || after.running != null) error("Uncertain 未清在途相位: $where")
            if (after.uncertain?.label != event.label) error("Uncertain 未写 uncertain: $where")
        }
        if (event is ControlPhaseEvent.SentUnconfirmed && facts.canWriteFor(event)) {
            if (after.queued != null || after.running != null || after.uncertain != null) {
                error("SentUnconfirmed 未清在途相位: $where")
            }
            if (after.message != null || after.failed) error("SentUnconfirmed 未清 message/failed: $where")
        }
    }

    private fun states(): Sequence<ControlPhaseState> = sequence {
        val queued = listOf(
            null,
            QueuedPhase("A", 0L, 0L),
            QueuedPhase("A", 0L, 1L),
            QueuedPhase("B", 1L, 1L),
            QueuedPhase("B", 1L, 2L),
        )
        val running = listOf(null, RunningPhase("A", 0L), RunningPhase("B", 1L))
        val uncertain = listOf(null, UncertainPhase("A", 0L), UncertainPhase("B", 1L))
        for (q in queued) {
            for (r in running) {
                if (q != null && r != null) continue
                for (u in uncertain) {
                    for (message in listOf(null, "m")) {
                        for (failed in listOf(false, true)) {
                            yield(ControlPhaseState(q, r, u, message, failed))
                        }
                    }
                }
            }
        }
    }

    private fun events(): List<ControlPhaseEvent> = buildList {
        for (label in listOf("A", "B")) {
            for (now in listOf(0L, 1L)) {
                for (ttl in listOf(0L, 1L)) add(ControlPhaseEvent.Queue(label, now, ttl))
                for (hasEffect in listOf(false, true)) {
                    add(ControlPhaseEvent.Preview(label, now, hasEffect))
                    add(ControlPhaseEvent.Begin(label, now, hasEffect))
                    add(ControlPhaseEvent.SentUnconfirmed(label, "r", now, hasEffect))
                }
                add(ControlPhaseEvent.Uncertain(label, now))
                add(ControlPhaseEvent.Succeed(label, now))
            }
        }
        for (message in listOf(null, "m")) {
            for (failed in listOf(false, true)) add(ControlPhaseEvent.Finish(message, failed))
        }
        add(ControlPhaseEvent.ClearMessage)
        add(ControlPhaseEvent.ResolveUncertain)
        for (message in listOf(null, "m")) {
            for (failed in listOf(false, true)) {
                add(ControlPhaseEvent.Settled(message, failed, "A", 1L, 1L))
            }
        }
    }

    private fun ControlPhaseEvent.writesOrClears(): Boolean = when (this) {
        is ControlPhaseEvent.Queue,
        is ControlPhaseEvent.Preview,
        is ControlPhaseEvent.Begin,
        is ControlPhaseEvent.Finish,
        is ControlPhaseEvent.Uncertain,
        is ControlPhaseEvent.SentUnconfirmed,
        is ControlPhaseEvent.Succeed,
        is ControlPhaseEvent.Settled,
        -> true
        is ControlPhaseEvent.ClearMessage,
        is ControlPhaseEvent.ResolveUncertain,
        -> false
    }

    private fun ControlPhaseFacts.canWriteFor(event: ControlPhaseEvent): Boolean {
        val id = event.fixedPendingId(this) ?: return true
        if (id <= 0L) return true
        return activeId == 0L || id >= activeId
    }

    private fun ControlPhaseFacts.canClearFor(event: ControlPhaseEvent): Boolean {
        val id = event.fixedPendingId(this) ?: return true
        if (id <= 0L) return true
        return activeId == 0L || activeId == id
    }

    private fun ControlPhaseEvent.fixedPendingId(facts: ControlPhaseFacts): Long? =
        if (this is ControlPhaseEvent.ClearMessage || this is ControlPhaseEvent.ResolveUncertain) {
            null
        } else {
            facts.pendingId
        }
}
