package com.milan.b01.ui.home

import com.milan.b01.data.VerificationPhase
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommand

/**
 * 首页所有控车入口共用的闸门状态。
 *
 * 以前这里是 `String?`：`null` 表示可点，非 null 既可能是"某条指令在途"（卡片显示 busy），
 * 也可能是"结果待确认"（只禁用、不显示 busy）。后一种情况借了一个哨兵文案
 * `"（结果确认中）"` 来表达——它的正确性完全依赖"这个字符串永远不等于任何指令名"，
 * 一个改名的指令或多语言的 label 就能让所有按钮在待确认时静默变成可点。
 *
 * 现在把"为什么挡着"变成一个显式三态：禁用不再是"某个字符串恰好不为空"的副作用。
 */
internal sealed interface ControlGate {

    /** 没有任何指令在途、也没有待确认结果：按钮可点。 */
    data object Open : ControlGate

    /** 这条指令正在执行（含按下后读密码的一小段）：对应卡片显示 busy，其余禁用。 */
    data class Running(val key: CommandKey) : ControlGate

    /** 有结果还没确认的指令：全部禁用，但没有任何卡片显示成"某某执行中"。 */
    data object Blocked : ControlGate
}

/** 闸门是否放行。 */
internal val ControlGate.isOpen: Boolean get() = this == ControlGate.Open

/**
 * 这条指令是不是正被闸门挡着/正在执行的那一条。
 *
 * 用身份比对而不是文案：`busy` 只应出现在用户真正点的那一张按钮上。
 */
internal fun ControlGate.busyWith(command: ControlCommand?): Boolean =
    command != null && this == ControlGate.Running(command.key)

/**
 * 把首页状态折算成闸门。
 *
 * [HomeUiState.startingCommand] 也纳入闸门：手指按下后读密码/启动下发的那一小段，
 * 卡片和快捷按钮都必须立刻显示忙碌，不能等 HTTP 真正发出才反馈。
 */
internal fun controlGate(state: HomeUiState): ControlGate {
    state.startingCommand?.let { return ControlGate.Running(it) }
    state.runningCommand?.let { return ControlGate.Running(it) }
    val blocked = state.uncertainCommand != null ||
        state.verification?.phase == VerificationPhase.WAITING ||
        state.verificationExtraCount > 0
    return if (blocked) ControlGate.Blocked else ControlGate.Open
}
