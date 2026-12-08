package com.milan.b01.control

/**
 * 控车展示相位的纯内核。
 *
 * 这里只回答三个问题，不碰 SharedPreferences、不碰 Context、不读系统时钟：
 *
 * 1. 这次事件之后，排队 / 执行中 / 待裁决 / 结果文案分别是什么；
 * 2. 乐观 effect 该保留、清除，还是重新写一份；
 * 3. “已发出待确认”该清掉、写主槽位，还是塞进附加集合。
 *
 * 持久化仍留在 `data/ControlPhaseStore`：它把旧值读成 [ControlPhaseFacts]，调 [reduce]，
 * 再把差异写回一次 edit。这样迁移规则可以穷举测试，而键名、旧数据迁移、TTL
 * 这些兼容逻辑不离开 data 层。
 */
data class QueuedPhase(val label: String, val sinceMs: Long, val untilMs: Long)

data class RunningPhase(val label: String, val sinceMs: Long)

data class UncertainPhase(val label: String, val sinceMs: Long)

/**
 * 三个槽位分别对应旧实现里的三组键，保留独立字段而不是一个枚举：
 *
 * 旧代码里 `queue` / `begin` 只清 pending 与 queued，**不清 uncertain**；
 * 如果这里合并成单一 phase，会在“待裁决时又被排队”这种边角上改变行为。
 */
data class ControlPhaseState(
    val queued: QueuedPhase? = null,
    val running: RunningPhase? = null,
    val uncertain: UncertainPhase? = null,
    val message: String? = null,
    val failed: Boolean = false,
)

/** 乐观展示 effect 的写指令；label / 时间由事件带入，内核不读时钟。 */
sealed interface EffectDirective {
    data object Keep : EffectDirective

    data object Clear : EffectDirective

    data class Set(val label: String, val atMs: Long) : EffectDirective

    data class Renew(val atMs: Long) : EffectDirective
}

/** “已发出、待确认”的写指令。 */
sealed interface VerificationDirective {
    data object Keep : VerificationDirective

    data object Clear : VerificationDirective

    /** 写主槽位：label / WAITING / reason / since。 */
    data class SetWaiting(
        val label: String,
        val reason: String,
        val sinceMs: Long,
    ) : VerificationDirective

    /** 主槽位已被另一条 WAITING 占用：本条只进附加集合。 */
    data class AddExtra(val label: String) : VerificationDirective
}

/**
 * 一次迁移需要的外部事实。
 *
 * [pendingId] 是本次事件的队列行 id：`null` / `<= 0` 表示测试或旧入口，按兼容路径放行。
 * [activeId] / [effectId] 来自当前持久化状态，用来挡住迟到回执。
 */
data class ControlPhaseFacts(
    val state: ControlPhaseState,
    val vin: String,
    val pendingId: Long?,
    val activeId: Long,
    val effectLabel: String?,
    val effectVin: String?,
    val effectId: Long,
    val verifyLabel: String?,
    val verifyWaiting: Boolean,
    val verifyExtra: Set<String> = emptySet(),
)

sealed interface ControlPhaseEvent {
    data class Queue(val label: String, val nowMs: Long, val ttlMs: Long) : ControlPhaseEvent

    data class Preview(
        val label: String,
        val nowMs: Long,
        val hasDisplayEffect: Boolean,
        /** effect 的语义锚点（指令下发时刻）；0 回退到 [nowMs]。 */
        val issuedAtMs: Long = 0L,
    ) : ControlPhaseEvent

    data class Begin(
        val label: String,
        val nowMs: Long,
        val hasDisplayEffect: Boolean,
        /** effect 的语义锚点（指令下发时刻）；0 回退到 [nowMs]，兼容老路径/测试。 */
        val issuedAtMs: Long = 0L,
    ) : ControlPhaseEvent

    data class Finish(val message: String?, val failed: Boolean) : ControlPhaseEvent

    data object ClearMessage : ControlPhaseEvent

    data class Uncertain(val label: String, val nowMs: Long) : ControlPhaseEvent

    data object ResolveUncertain : ControlPhaseEvent

    data class SentUnconfirmed(
        val label: String,
        val reason: String,
        val nowMs: Long,
        val hasDisplayEffect: Boolean,
        /** effect 的语义锚点（指令下发时刻）；0 回退到 [nowMs]。 */
        val issuedAtMs: Long = 0L,
    ) : ControlPhaseEvent

    data class Succeed(
        val label: String,
        val nowMs: Long,
        /** effect 的语义锚点（指令下发时刻）；0 回退到 [nowMs]。 */
        val issuedAtMs: Long = 0L,
    ) : ControlPhaseEvent

    /**
     * 终态一次收口：相位与 effect 在同一次迁移里写完（W2）。
     *
     * @param effectLabel 成功时要保留的目标态指令名；null 表示没有可展示目标态（瞬时动作）。
     * @param issuedAtMs 成功时 effect 的锚点；0 回退到当前墙钟。
     */
    data class Settled(
        val message: String?,
        val failed: Boolean,
        val effectLabel: String?,
        val issuedAtMs: Long,
        val nowMs: Long,
    ) : ControlPhaseEvent
}

data class ControlPhaseTransition(
    val state: ControlPhaseState,
    val effect: EffectDirective = EffectDirective.Keep,
    val verification: VerificationDirective = VerificationDirective.Keep,
)

object ControlPhaseMachine {

    fun reduce(facts: ControlPhaseFacts, event: ControlPhaseEvent): ControlPhaseTransition =
        when (event) {
            is ControlPhaseEvent.Queue -> queue(facts, event)
            is ControlPhaseEvent.Preview -> preview(facts, event)
            is ControlPhaseEvent.Begin -> begin(facts, event)
            is ControlPhaseEvent.Finish -> finish(facts, event)
            ControlPhaseEvent.ClearMessage -> unchanged(facts).copy(
                state = facts.state.copy(message = null, failed = false),
            )
            is ControlPhaseEvent.Uncertain -> uncertain(facts, event)
            ControlPhaseEvent.ResolveUncertain -> unchanged(facts).copy(
                state = facts.state.copy(uncertain = null),
            )
            is ControlPhaseEvent.SentUnconfirmed -> sentUnconfirmed(facts, event)
            is ControlPhaseEvent.Succeed -> succeed(facts, event)
            is ControlPhaseEvent.Settled -> settled(facts, event)
        }

    private fun queue(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.Queue,
    ): ControlPhaseTransition {
        if (!facts.canWrite()) return unchanged(facts)
        return ControlPhaseTransition(
            state = facts.state.copy(
                queued = QueuedPhase(
                    label = event.label,
                    sinceMs = event.nowMs,
                    untilMs = event.nowMs + event.ttlMs.coerceAtLeast(0L),
                ),
                running = null,
                message = null,
            ),
            // 新指令开始：上一条的乐观翻面不能继续冒充本车当前状态。
            effect = EffectDirective.Clear,
            verification = facts.verificationForNewCommand(event.label),
        )
    }

    private fun preview(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.Preview,
    ): ControlPhaseTransition {
        if (!facts.canWrite() || !event.hasDisplayEffect) return unchanged(facts)
        return unchanged(facts).copy(
            effect = EffectDirective.Set(event.label, anchor(event.issuedAtMs, event.nowMs)),
        )
    }

    private fun begin(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.Begin,
    ): ControlPhaseTransition {
        if (!facts.canWrite()) return unchanged(facts)
        return ControlPhaseTransition(
            state = facts.state.copy(
                queued = null,
                running = RunningPhase(event.label, event.nowMs),
                message = null,
            ),
            // 有可展示目标态的指令在“开始执行”时就翻面；鸣笛这类翻不出字段的指令只清旧 effect。
            effect = if (event.hasDisplayEffect) {
                EffectDirective.Set(event.label, anchor(event.issuedAtMs, event.nowMs))
            } else {
                EffectDirective.Clear
            },
            verification = facts.verificationForNewCommand(event.label),
        )
    }

    private fun finish(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.Finish,
    ): ControlPhaseTransition {
        if (!facts.canClear()) return unchanged(facts)
        val text = event.message?.takeIf { it.isNotBlank() }
        return unchanged(facts).copy(
            state = facts.state.copy(
                queued = null,
                running = null,
                message = text,
                failed = text != null && event.failed,
            ),
            // 失败要撤回“执行中翻过去”的那一帧；成功保留 effect，等下一次真实车况刷新。
            effect = if (event.failed && facts.effectMatches()) {
                EffectDirective.Clear
            } else {
                EffectDirective.Keep
            },
        )
    }

    private fun uncertain(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.Uncertain,
    ): ControlPhaseTransition {
        if (!facts.canWrite()) return unchanged(facts)
        return ControlPhaseTransition(
            state = facts.state.copy(
                queued = null,
                running = null,
                uncertain = UncertainPhase(event.label, event.nowMs),
                message = null,
                failed = false,
            ),
            effect = if (facts.effectMatches()) EffectDirective.Clear else EffectDirective.Keep,
            verification = facts.verificationForNewCommand(event.label),
        )
    }

    private fun sentUnconfirmed(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.SentUnconfirmed,
    ): ControlPhaseTransition {
        if (!facts.canWrite()) return unchanged(facts)
        val next = facts.state.copy(
            queued = null,
            running = null,
            uncertain = null,
            message = null,
            failed = false,
        )
        // 主槽位已被另一条 WAITING 占用：本条只进附加集合，不能把第一条顶丢。
        val anotherWaiting = facts.verifyLabel != null &&
            facts.verifyLabel != event.label &&
            facts.verifyWaiting
        if (anotherWaiting) {
            return ControlPhaseTransition(
                state = next,
                effect = if (facts.effectMatches()) {
                    EffectDirective.Clear
                } else {
                    EffectDirective.Keep
                },
                verification = VerificationDirective.AddExtra(event.label),
            )
        }
        val effect = when {
            // 已发出待确认的锁存动作保留点击时翻过去的状态，否则图标会先翻后跳回旧值。
            facts.effectLabel == event.label &&
                event.hasDisplayEffect &&
                facts.effectMatches() -> EffectDirective.Renew(anchor(event.issuedAtMs, event.nowMs))

            facts.effectMatches() -> EffectDirective.Clear
            else -> EffectDirective.Keep
        }
        return ControlPhaseTransition(
            state = next,
            effect = effect,
            verification = VerificationDirective.SetWaiting(event.label, event.reason, event.nowMs),
        )
    }

    private fun succeed(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.Succeed,
    ): ControlPhaseTransition {
        if (!facts.canWrite()) return unchanged(facts)
        return unchanged(facts).copy(
            effect = EffectDirective.Set(event.label, anchor(event.issuedAtMs, event.nowMs)),
        )
    }

    /**
     * 终态一次收口（W2）：把在途相位清掉，相位与 effect 在同一次迁移里给出。
     *
     * 成功：保留目标态 effect（锚点 issuedAtMs）；失败/取消：撤掉属于本条的 effect。
     * 与先写 DB 行、再分两次写镜像的旧顺序不同，这里相位 + effect 是一份结果，
     * 外层一次 `edit {}` 落盘，不会出现“相位清了、effect 还挂着”的中间帧。
     */
    private fun settled(
        facts: ControlPhaseFacts,
        event: ControlPhaseEvent.Settled,
    ): ControlPhaseTransition {
        if (!facts.canClear()) return unchanged(facts)
        val text = event.message?.takeIf { it.isNotBlank() }
        val effect = when {
            event.failed && facts.effectMatches() -> EffectDirective.Clear
            !event.failed && event.effectLabel != null ->
                EffectDirective.Set(event.effectLabel, anchor(event.issuedAtMs, event.nowMs))
            else -> EffectDirective.Keep
        }
        return ControlPhaseTransition(
            state = facts.state.copy(
                queued = null,
                running = null,
                uncertain = null,
                message = text,
                failed = text != null && event.failed,
            ),
            effect = effect,
        )
    }

    /** effect 锚点：优先指令下发时刻 issuedAtMs；缺失时回退事件墙钟。 */
    private fun anchor(issuedAtMs: Long, nowMs: Long): Long =
        issuedAtMs.takeIf { it > 0L } ?: nowMs

    private fun unchanged(facts: ControlPhaseFacts): ControlPhaseTransition =
        ControlPhaseTransition(facts.state)

    /** 新指令写入：只允许覆盖更老的 id，拒绝被更老的迟到写入盖住。 */
    private fun ControlPhaseFacts.canWrite(): Boolean {
        val id = pendingId ?: return true
        if (id <= 0L) return true
        return activeId == 0L || id >= activeId
    }

    /** 收尾清理：只允许清当前展示的那一条。 */
    private fun ControlPhaseFacts.canClear(): Boolean {
        val id = pendingId ?: return true
        if (id <= 0L) return true
        return activeId == 0L || activeId == id
    }

    /** 这份 effect 是否属于本车、本条指令。 */
    private fun ControlPhaseFacts.effectMatches(): Boolean {
        val effectVinValue = effectVin.orEmpty()
        if (effectVinValue.isNotBlank() && effectVinValue != vin) return false
        val id = pendingId ?: return true
        if (id <= 0L) return true
        return effectId == 0L || effectId == id
    }

    /**
     * 新指令开始时的待确认清理：
     * 只有“另一条仍在 WAITING”才保留，同一条或已结案的一律清掉。
     */
    private fun ControlPhaseFacts.verificationForNewCommand(
        label: String,
    ): VerificationDirective =
        if (verifyLabel != null && verifyLabel != label && verifyWaiting) {
            VerificationDirective.Keep
        } else {
            VerificationDirective.Clear
        }
}
