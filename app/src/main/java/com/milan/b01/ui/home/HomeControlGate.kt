package com.milan.b01.ui.home

import com.milan.b01.data.VerificationPhase

/**
 * 次级控车卡片的统一闸门。
 *
 * `running != null` 表示“有指令在途，按钮禁用”。待裁决时借同一个开关把按钮关掉：
 * 塞一个永远不会等于任何指令名的哨兵值，效果是全部按钮禁用、但没有一张卡片
 * 显示成“某某执行中”。（快速控车网格有专门的 `uncertain` 参数，不用哨兵。）
 *
 * [HomeUiState.startingCommand] 也纳入闸门：手指按下后读密码/启动下发的那一小段，
 * 卡片和快捷按钮都必须立刻显示忙碌，不能等 HTTP 真正发出才反馈。
 */
internal fun controlGate(state: HomeUiState): String? = when {
    state.startingCommand != null -> state.startingCommand
    state.runningCommand != null -> state.runningCommand
    state.uncertainCommand != null -> UNRESOLVED_GATE
    state.verification?.phase == VerificationPhase.WAITING -> UNRESOLVED_GATE
    state.verificationExtraCount > 0 -> UNRESOLVED_GATE
    else -> null
}

private const val UNRESOLVED_GATE = "（结果确认中）"
