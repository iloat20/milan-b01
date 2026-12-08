package com.milan.b01.control

/** 一条指令在生命周期内被记录的阶段。 */
enum class ControlStage {
    /** 点击入队（落 PENDING 行、排队相位）。 */
    SUBMIT,

    /** 被 FGS / Worker claim 成 RUNNING。 */
    CLAIM,

    /** 请求真正发往车端。 */
    SEND,

    /** 收到平台/网关回执（成功 / 未确认 / 失败分类完成）。 */
    ACK,

    /** 乐观 effect 落到展示镜像。 */
    EFFECT,

    /** 佐证阶段：遥测裁决 / 收尾完成。 */
    VERIFY,
}

/** 一条指令的时间线记录；0 表示该阶段尚未到达。 */
data class ControlTimelineEntry(
    val pendingId: Long,
    val label: String,
    var submitAtMs: Long = 0L,
    var claimAtMs: Long = 0L,
    var sendAtMs: Long = 0L,
    var ackAtMs: Long = 0L,
    var effectAtMs: Long = 0L,
    var verifyAtMs: Long = 0L,
)

/**
 * 指令时间线内存台账：只保留最近 [maxEntries] 条。
 *
 * 纯内存、不读时钟、不碰持久化；便于在 JVM 单测里把六个阶段钉死。落盘与 logcat
 * 由外层（app 层）负责，这里只维护“哪条指令走到了哪一步、各是什么时刻”。
 */
class ControlTimeline(private val maxEntries: Int = MAX_ENTRIES) {

    private val entries = LinkedHashMap<Long, ControlTimelineEntry>()

    /** 记录一次阶段推进；重复记录同一阶段会覆盖成最新时刻。 */
    @Synchronized
    fun mark(pendingId: Long, label: String, stage: ControlStage, atMs: Long) {
        if (pendingId <= 0L) return
        val entry = entries.getOrPut(pendingId) { ControlTimelineEntry(pendingId, label) }
        when (stage) {
            ControlStage.SUBMIT -> entry.submitAtMs = atMs
            ControlStage.CLAIM -> entry.claimAtMs = atMs
            ControlStage.SEND -> entry.sendAtMs = atMs
            ControlStage.ACK -> entry.ackAtMs = atMs
            ControlStage.EFFECT -> entry.effectAtMs = atMs
            ControlStage.VERIFY -> entry.verifyAtMs = atMs
        }
        // 重新插入到尾部：最近活动的排在后面，淘汰时先丢最老的。
        entries.remove(pendingId)
        entries[pendingId] = entry
        while (entries.size > maxEntries) {
            entries.remove(entries.keys.first())
        }
    }

    /** 当前台账的快照，按最近活动顺序；返回副本，外层改不到内部状态。 */
    @Synchronized
    fun snapshot(): List<ControlTimelineEntry> = entries.values.map { it.copy() }

    companion object {
        /** 时间线只留最近 50 条，避免长时间运行后内存无限增长。 */
        const val MAX_ENTRIES = 50

        /**
         * logcat 单行格式：`Milan control <id> submit=.. claim=.. send=.. ack=.. effect=.. verify=..`。
         * 未到达的阶段记 0，排查时一眼能看出卡在发送还是卡在回执。
         */
        fun formatLine(entry: ControlTimelineEntry): String =
            "Milan control ${entry.pendingId} " +
                "submit=${entry.submitAtMs} " +
                "claim=${entry.claimAtMs} " +
                "send=${entry.sendAtMs} " +
                "ack=${entry.ackAtMs} " +
                "effect=${entry.effectAtMs} " +
                "verify=${entry.verifyAtMs}"
    }
}
