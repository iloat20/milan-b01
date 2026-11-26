package com.milan.b01.domain

import com.milan.b01.data.VerificationPhase

/**
 * 控车前的单飞判定：同一台车同一时刻只允许一条指令在跑 / 排队 / 待确认。
 *
 * 规则本身不难，难的是"三个入口共用一份"。之前在 `enqueue` 与 `executeInline`
 * 各写一遍，改了其中一处、另一处忘了，就会变成"小组件能连点、首页不能"。
 *
 * [activeCount] 用函数而不是直接收 [com.milan.b01.data.ControlQueue]：
 * 判定规则因此可以在纯 JVM 上测，不需要 SQLite。
 */
class ControlPreflight(
    private val mirror: ControlMirror,
    private val activeCount: suspend (String) -> Int,
) {

    /**
     * 镜像口径：正在执行 / 已排队 / 结果确认中 / 已发出待确认，任一命中都拒绝。
     *
     * 镜像只是展示层缓存，可能被别的进程清掉；它负责"用户体验上的快速失败"，
     * 真正的权威闸门是 [queueBlockedReason]。
     */
    fun mirrorBlockReason(): String? {
        val snapshot = mirror.peek() ?: return null
        snapshot.pendingLabel?.let { return "$it 正在执行，请稍候" }
        snapshot.queuedLabel?.let { return "$it 已排队，请稍候" }
        snapshot.uncertainLabel?.let { return "$it 结果确认中，请稍候" }
        snapshot.verification?.takeIf { it.phase == VerificationPhase.WAITING }
            ?.let { return "${it.label} 待车辆确认，请稍候" }
        // 多一条未裁决指令就多发一次控车，是真实的安全风险：不能只靠 UI 置灰。
        if (snapshot.verificationExtraCount > 0) return "还有待确认的控车指令，请先刷新车况"
        return null
    }

    /** 数据库口径：队列行才是跨进程的权威闸门。 */
    suspend fun queueBlockedReason(vin: String): String? =
        if (activeCount(vin) > 0) "已有控车指令在队列或执行中，请稍候" else null
}
