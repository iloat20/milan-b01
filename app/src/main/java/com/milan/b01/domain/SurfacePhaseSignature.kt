package com.milan.b01.domain

import com.milan.b01.data.StatusSnapshot

/**
 * 控车相位指纹：桌面此刻该显示“执行中 / 已排队 / 待确认 / 结果文案”中的哪一种。
 *
 * 为什么要单独拎出来进推送指纹：车况指纹 [StatusSignature] 只包含车端字段，控车收口
 * （执行中→成功/失败）不改 SOC、锁止这些值，于是 30 秒轮询会判定“内容没变”而不重画。
 * 收口那次主动重画一旦被系统漏掉（进程被杀、启动器还在应用点击那一帧），桌面就停在前
 * 一相位，直到下一次车况真的变化——用户看到的是“执行中永远不结束”。
 *
 * 指纹进 [SurfacePushThrottle] 后，相位一变就必然重画一次，不依赖某一次回调是否送达。
 */
internal object SurfacePhaseSignature {

    fun of(snapshot: StatusSnapshot?): String {
        if (snapshot == null) return "-"
        val verification = snapshot.verification
        return buildString {
            append(snapshot.pendingLabel.orEmpty()).append('|')
            append(snapshot.queuedLabel.orEmpty()).append('|')
            append(snapshot.uncertainLabel.orEmpty()).append('|')
            append(verification?.label.orEmpty()).append('|')
            append(verification?.phase?.name.orEmpty()).append('|')
            append(snapshot.verificationExtraCount).append('|')
            append(snapshot.controlMessage.orEmpty()).append('|')
            append(snapshot.controlFailed)
        }
    }
}
