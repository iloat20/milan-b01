package com.milan.b01.data

/**
 * 队列行状态与展示镜像相位的同阶段一致性断言（W2）。
 *
 * 跨存储（Room + SharedPreferences）做不到真正的单事务；这里给一条可在 JVM 单测里
 * 复用的纯判定：给定队列行与展示快照，检查相位槽位是否与行状态同阶段。验收时可以在
 * 随机中断 / 重放之后对每条活动行跑一遍，不通过即说明有中间态残留。
 *
 * 终态行（[ControlQueueStatus.TERMINAL]）不允许再残留任何在途槽位；终态结果卡片
 * （[StatusSnapshot.controlMessage]）不在检查范围内——那是用户需要看到的结案文案。
 */
object ControlStageConsistency {

    /** 返回不一致原因；null 表示同阶段。 */
    fun mismatch(row: PendingControlCommand?, snapshot: StatusSnapshot?): String? {
        if (row == null) return null
        val pending = snapshot?.pendingLabel
        val queued = snapshot?.queuedLabel
        val uncertain = snapshot?.uncertainLabel
        val waiting = snapshot?.verification?.phase == VerificationPhase.WAITING
        val transientSlot = pending != null || queued != null || uncertain != null || waiting
        return when (row.status) {
            ControlQueueStatus.PENDING ->
                if (pending == null && queued == null) "PENDING 行缺少排队/执行中相位" else null

            ControlQueueStatus.RUNNING ->
                if (pending == null) "RUNNING 行缺少执行中相位" else null

            ControlQueueStatus.UNCERTAIN ->
                if (uncertain == null) "UNCERTAIN 行缺少结果确认中相位" else null

            ControlQueueStatus.SENT_UNCONFIRMED ->
                if (!waiting) "SENT_UNCONFIRMED 行缺少待确认相位" else null

            in ControlQueueStatus.TERMINAL ->
                if (transientSlot) "终态行 ${row.status} 仍残留在途相位" else null

            else -> null
        }
    }

    /** 同阶段直接返回；不一致抛 [IllegalStateException]，供单测断言。 */
    fun assertSameStage(row: PendingControlCommand?, snapshot: StatusSnapshot?) {
        mismatch(row, snapshot)?.let { throw IllegalStateException(it) }
    }
}
