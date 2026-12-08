package com.milan.b01.data

import android.util.Log
import com.milan.b01.control.ControlStage
import com.milan.b01.control.ControlTimeline
import com.milan.b01.control.ControlTimelineEntry

/**
 * 进程内指令时间线台账 + logcat 单行输出（W4）。
 *
 * 纯内核 [ControlTimeline] 在 `:core`（可 JVM 测试、不碰 Android）；这里只持有实例、
 * 补墙钟时刻、打 logcat。台账只留最近 50 条，DEBUG / release 都打 D 级：release 排查
 * 同样能在 logcat 里看出一条指令卡在发送还是卡在回执。
 */
object ControlTimelineBus {

    private val timeline = ControlTimeline()

    /** 记录一次阶段推进；缺省时刻取当前墙钟。 */
    fun mark(pendingId: Long, label: String, stage: ControlStage, atMs: Long = System.currentTimeMillis()) {
        timeline.mark(pendingId, label, stage, atMs)
        val entry = timeline.snapshot().firstOrNull { it.pendingId == pendingId } ?: return
        Log.d("Milan", ControlTimeline.formatLine(entry))
    }

    /** 当前台账快照（最近活动顺序），供 DEBUG 调试页/排查读取。 */
    fun snapshot(): List<ControlTimelineEntry> = timeline.snapshot()
}
