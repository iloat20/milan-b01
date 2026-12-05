package com.milan.b01.ui.home

import com.milan.b01.data.StatusOptimism
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.VehicleStatus
import com.milan.b01.domain.ControlOutcome

/**
 * 控车返回后首页状态的纯映射。
 *
 * 从 [HomeViewModel] 抽出，避免把“点击即翻”的字段规则继续堆在已经接近 470 行的
 * ViewModel 里；同时让锁/充电这类必须同时改字段和信号的路径可以被单测直接锁住。
 *
 * [baseline] 是点击前的车况：失败、排队、被忽略都必须退回它，不能在界面上留下
 * 一条“其实没发出去”的目标状态。但退回只能退到“不比当前更新”的帧——控车等待期间
 * 首页轮询可能已经写入了更新的 SOC/锁止状态，不能拿点击前的旧帧把它盖掉。
 * 待确认则保留点击时翻过去的值，等遥测裁决。
 */
internal fun HomeUiState.afterControlOutcome(
    outcome: ControlOutcome,
    commandLabel: String,
    momentary: Boolean,
    baseline: VehicleStatus?,
    mirrorSnapshot: StatusSnapshot? = null,
): HomeUiState = when (outcome) {
    ControlOutcome.Completed -> copy(
        runningCommand = null,
        controlMessage = if (momentary) "「$commandLabel」已执行" else null,
        controlFailed = false,
        status = status?.let { StatusOptimism.applyTo(it, commandLabel) },
    )

    is ControlOutcome.Sent -> copy(
        runningCommand = null,
        controlMessage = outcome.message,
        controlFailed = false,
    )

    is ControlOutcome.Ignored -> copy(
        runningCommand = null,
        controlMessage = outcome.reason,
        controlFailed = false,
        status = statusAfterRevert(baseline),
    )

    is ControlOutcome.Queued -> copy(
        runningCommand = null,
        controlMessage = outcome.message,
        controlFailed = false,
        status = statusAfterRevert(baseline),
    )

    is ControlOutcome.Unconfirmed -> copy(
        runningCommand = null,
        controlMessage = null,
        controlFailed = false,
        verification = mirrorSnapshot?.verification,
        verificationExtraCount = mirrorSnapshot?.verificationExtraCount ?: 0,
    )

    is ControlOutcome.Failed -> copy(
        runningCommand = null,
        controlMessage = outcome.message,
        controlFailed = true,
        status = statusAfterRevert(baseline),
    )
}

/**
 * 只回退到点击前的帧，不覆盖等待期间已经到达的新车况。
 *
 * - 当前没有车况：保持 null，不能把 baseline 复活成“最新”；
 * - 点击前没有车况：保留等待期间轮询写入的新帧，不能清空；
 * - 当前帧不比 baseline 新：说明还是点击前那一帧（可能被乐观翻转），退回 baseline；
 * - 当前帧更新：轮询已经拿到更新证据，保留它。
 */
internal fun HomeUiState.statusAfterRevert(baseline: VehicleStatus?): VehicleStatus? {
    val current = status ?: return null
    if (baseline == null) return current
    return if (current.receivedAtMs <= baseline.receivedAtMs) baseline else current
}
