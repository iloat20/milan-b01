package com.milan.b01.data

import android.content.Context
import android.content.SharedPreferences
import com.milan.b01.control.ControlPhaseEvent
import com.milan.b01.control.ControlPhaseMachine
import java.util.concurrent.ConcurrentHashMap

/**
 * 控车相位：已排队 / 执行中 / 结果确认中 / 结果文案 / 乐观 effect。
 *
 * 只碰“展示相位”，不碰快照里的车况字段；后者由 [StatusSnapshotStore] 负责。
 * 每写一次相位都让快照缓存失效，下一次 [StatusSnapshotStore.peek] 才会读到新相位。
 *
 * 迁移规则本身已经搬到 `:core` 的 [ControlPhaseMachine]（纯函数、可穷举）；
 * 这里只做三件事：解析 VIN、跑一次旧 key 迁移、把 [ControlPhasePersistence]
 * 读出的旧状态喂给内核并把差异写回一次 `edit {}`。
 */
internal object ControlPhaseStore {

    /**
     * 按 VIN 分片的读写锁：同一台车的相位 RMW（读 facts → 内核 reduce → 写回）必须串行，
     * 避免并发两帧各自读同一旧状态、后写覆盖先写；不同 VIN 不互斥，仍可并行。
     * 锁内不再回调本对象的公共写方法（after 只改 Editor），不存在重入死锁。
     */
    private val phaseLocks = ConcurrentHashMap<String, Any>()

    /**
     * 收到指令、已落库并入队，但 Worker 还没开始执行。
     *
     * 与 [begin] 分开的理由：系统入口的 onClick 返回之后 WorkManager 才会调度 Worker，
     * 中间可能隔几百毫秒也可能隔几分钟（Doze）。这段只能叫“已排队”。
     */
    fun queue(
        context: Context,
        label: String,
        vin: String,
        ttlMs: Long = StatusMirrorKeys.PENDING_TTL_MS,
        pendingId: Long? = null,
    ) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return queue(context, label, targetVin, ttlMs, pendingId)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.Queue(label, System.currentTimeMillis(), ttlMs),
        ) {
            ControlPhaseIdentity.markActive(this, targetVin, pendingId)
        }
    }

    /**
     * 点击瞬间的乐观预览：只写展示层 effect，把状态翻到指令的目标一侧
     * （解锁→未上锁、开后备箱→后备箱未关）。
     *
     * 与 [noteSuccess] 的差别只有一个字段：不写 `LAST_CONTROL_AT`——那是“控车完成时间”，
     * 还没拿到结果就改掉它，等于在桌面上伪造一次完成。原始遥测不受影响（`peekObserved`）。
     * 失败/取消收口时由 [finish]、[markUncertain] 撤掉这份 effect；已发出待确认时
     * [markSentUnconfirmed] 会把它续期到裁决窗口，避免图标先翻后跳回旧值。
     */
    fun preview(context: Context, label: String, vin: String, pendingId: Long? = null) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return preview(context, label, targetVin, pendingId)
        // 没有可展示目标态的指令（鸣笛、解锁充电枪）不写 effect：翻了也没字段可变。
        if (!StatusSnapshotStore.hasDisplayEffect(label)) return
        val prefs = StatusMirrorKeys.prefs(context)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.Preview(label, System.currentTimeMillis(), hasDisplayEffect = true),
        )
    }

    /** Worker 真正开始执行：把“已排队”升级成“执行中”，两个键不能同时存在。 */
    fun begin(
        context: Context,
        label: String,
        vin: String,
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return begin(context, label, targetVin, pendingId, issuedAtMs)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.Begin(
                label = label,
                nowMs = System.currentTimeMillis(),
                hasDisplayEffect = StatusSnapshotStore.hasDisplayEffect(label),
                issuedAtMs = issuedAtMs,
            ),
        ) {
            ControlPhaseIdentity.markActive(this, targetVin, pendingId)
        }
    }

    /** 控车结束：清掉执行中与排队标记；[message] 为 null 表示成功（不保留提示）。 */
    fun finish(
        context: Context,
        message: String?,
        failed: Boolean,
        vin: String,
        pendingId: Long? = null,
    ) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return finish(context, message, failed, targetVin, pendingId)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.Finish(message, failed),
        ) {
            ControlPhaseIdentity.clearActive(this, targetVin)
        }
    }

    /**
     * 终态一次收口（W2）：在同一次镜像写入里把在途相位与 effect 一起落盘。
     *
     * 成功：清在途相位、保留 [effectLabel] 的目标态 effect（锚点 [issuedAtMs]，
     * 即指令下发时刻）；失败/取消：清在途相位并撤掉属于本条的 effect。
     * 相位与 effect 来自同一份内核迁移结果、一次 `edit {}` 提交，不会出现
     * “相位清了、effect 还挂着”或反过来的中间帧。
     */
    fun settle(
        context: Context,
        message: String?,
        failed: Boolean,
        effectLabel: String?,
        vin: String,
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return settle(context, message, failed, effectLabel, targetVin, pendingId, issuedAtMs)
        val now = System.currentTimeMillis()
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.Settled(
                message = message,
                failed = failed,
                effectLabel = effectLabel,
                issuedAtMs = issuedAtMs,
                nowMs = now,
            ),
        ) {
            ControlPhaseIdentity.clearActive(this, targetVin)
            if (!failed && effectLabel != null) {
                putLong(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_LAST_CONTROL_AT, targetVin), now)
            }
        }
    }

    /** 用户主动收起提示：连镜像一起清，避免小组件/磁贴继续显示旧失败文案。 */
    fun clearMessage(context: Context, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return clearMessage(context, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = null,
            event = ControlPhaseEvent.ClearMessage,
        )
    }

    /**
     * 指令结果未知：把“执行中/已排队”换成“结果确认中”，并清掉上一次的结果文案。
     *
     * 这条路径没有拿到本次执行证据，必须清掉上一条指令留下的乐观状态，
     * 否则旧 effect 会在有效期内继续冒充本次结果。
     */
    fun markUncertain(context: Context, label: String, vin: String, pendingId: Long? = null) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return markUncertain(context, label, targetVin, pendingId)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.Uncertain(label, System.currentTimeMillis()),
        ) {
            ControlPhaseIdentity.markActive(this, targetVin, pendingId)
        }
    }

    /** 裁决结束（成功、失败或放弃）：撤掉“结果确认中”。 */
    fun resolveUncertain(context: Context, vin: String) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return resolveUncertain(context, targetVin)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = null,
            event = ControlPhaseEvent.ResolveUncertain,
        )
    }

    /**
     * 已发出、未确认执行：撤掉“执行中/已排队/结果确认中”，写入待确认记录。
     *
     * **保留属于本条指令的展示 effect**：点击时已经翻到目标一侧，回执只是“平台收下了、
     * 车端还没证明”，不能在图标上又跳回旧值；否则首页/小组件都会出现“点了没反应”的闪回。
     * 原始遥测不受影响，裁决仍按真值走；effect 到期或裁定失败后自然回落。
     * 如果当前 effect 属于上一条指令，则必须清掉，不能拿旧结果冒充本次。
     */
    fun markSentUnconfirmed(
        context: Context,
        label: String,
        reason: UnconfirmedReason,
        vin: String,
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return markSentUnconfirmed(context, label, reason, targetVin, pendingId, issuedAtMs)
        val prefs = StatusMirrorKeys.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.SentUnconfirmed(
                label = label,
                reason = reason.name,
                nowMs = System.currentTimeMillis(),
                hasDisplayEffect = StatusSnapshotStore.hasDisplayEffect(label),
                issuedAtMs = issuedAtMs,
            ),
        ) {
            ControlPhaseIdentity.markActive(this, targetVin, pendingId)
        }
    }

    /** 控车结束后记录乐观状态；遥测滞后期内小组件/磁贴按指令语义显示。 */
    fun noteSuccess(
        context: Context,
        label: String,
        vin: String,
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) {
        val targetVin = StatusMirrorKeys.resolveControlVin(context, vin)
        if (targetVin != vin) return noteSuccess(context, label, targetVin, pendingId, issuedAtMs)
        val now = System.currentTimeMillis()
        val prefs = StatusMirrorKeys.prefs(context)
        apply(
            context = context,
            prefs = prefs,
            vin = targetVin,
            pendingId = pendingId,
            event = ControlPhaseEvent.Succeed(label, now, issuedAtMs),
        ) {
            // effect 只属于展示层。**不把 effect 应用后的控制字段写回基础快照**：
            // 否则 effect 过期后，乐观推断仍留在原始遥测里，下一次控车的
            // preState 会把“上一次指令的推断”当成“这次指令前的真实状态”。
            putLong(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_LAST_CONTROL_AT, targetVin), now)
        }
    }

    /** 仍在有效期内的乐观状态指令名；传 [vin] 时只接受同一台车的 effect。 */
    fun activeEffect(context: Context, vin: String?): String? {
        val prefs = StatusMirrorKeys.prefs(context)
        val effectVin = prefs.getString(StatusMirrorKeys.KEY_EFFECT_VIN, null).orEmpty()
        if (vin != null && effectVin.isNotBlank() && effectVin != vin) return null
        return prefs.getString(StatusMirrorKeys.KEY_EFFECT, null)
            ?.takeIf {
                StatusTtl.isFresh(
                    System.currentTimeMillis(),
                    prefs.getLong(StatusMirrorKeys.KEY_EFFECT_AT, 0L),
                    StatusMirrorKeys.EFFECT_TTL_MS,
                )
            }
    }

    /**
     * [activeEffect] 的写入时刻；无 effect、已过期或不属于 [vin] 时返回 0。
     *
     * 与 [activeEffect] 共用同一套 VIN/TTL 规则，调用方用这两个值判断 effect
     * 是否还能覆盖一轮更新的遥测。分开读一次 prefs 是为了让接口保持同步、
     * 不把一个数据类塞进 domain 端口。
     */
    fun activeEffectAt(context: Context, vin: String?): Long {
        val prefs = StatusMirrorKeys.prefs(context)
        val effectVin = prefs.getString(StatusMirrorKeys.KEY_EFFECT_VIN, null).orEmpty()
        if (vin != null && effectVin.isNotBlank() && effectVin != vin) return 0L
        val at = prefs.getLong(StatusMirrorKeys.KEY_EFFECT_AT, 0L)
        return at.takeIf {
            StatusTtl.isFresh(System.currentTimeMillis(), it, StatusMirrorKeys.EFFECT_TTL_MS)
        } ?: 0L
    }

    /** 当前 effect 绑定的队列行 id；0 表示老数据/未绑定，仲裁走兼容时间比较。 */
    fun activeEffectBoundId(context: Context, vin: String?): Long {
        val prefs = StatusMirrorKeys.prefs(context)
        val effectVin = prefs.getString(StatusMirrorKeys.KEY_EFFECT_VIN, null).orEmpty()
        if (vin != null && effectVin.isNotBlank() && effectVin != vin) return 0L
        return prefs.getLong(StatusMirrorKeys.KEY_EFFECT_ID, 0L)
    }

    /**
     * 读旧状态 → 跑内核 → 只写差异。
     *
     * 状态与指令都没变时（例如迟到回执被 id 挡下）不写盘、也不提交，
     * 这与旧实现“守卫失败就 return”的可观察行为一致。
     */
    private fun apply(
        context: Context,
        prefs: SharedPreferences,
        vin: String,
        pendingId: Long?,
        event: ControlPhaseEvent,
        after: SharedPreferences.Editor.() -> Unit = {},
    ) {
        val lock = phaseLocks.computeIfAbsent(vin) { Any() }
        synchronized(lock) {
            val facts = ControlPhasePersistence.read(prefs, vin, pendingId)
            val transition = ControlPhaseMachine.reduce(facts, event)
            if (ControlPhasePersistence.isNoOp(facts, transition)) return
            ControlPhasePersistence.apply(prefs, facts, transition, after)
            ControlStateStore.commit(context, event.commitCause())
        }
    }

    /** 提交归因：日志里能分辨这次重画是排队、预览还是终态，不用再靠调用点各发事件。 */
    private fun ControlPhaseEvent.commitCause(): String = when (this) {
        is ControlPhaseEvent.Queue -> "phase:queue"
        is ControlPhaseEvent.Preview -> "phase:preview"
        is ControlPhaseEvent.Begin -> "phase:begin"
        is ControlPhaseEvent.Finish -> "phase:finish"
        ControlPhaseEvent.ClearMessage -> "phase:clear-message"
        is ControlPhaseEvent.Uncertain -> "phase:uncertain"
        ControlPhaseEvent.ResolveUncertain -> "phase:resolve-uncertain"
        is ControlPhaseEvent.SentUnconfirmed -> "phase:sent-unconfirmed"
        is ControlPhaseEvent.Succeed -> "phase:success"
        is ControlPhaseEvent.Settled -> "phase:settled"
    }
}
