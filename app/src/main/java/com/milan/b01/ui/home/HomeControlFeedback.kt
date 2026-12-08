package com.milan.b01.ui.home

import com.milan.b01.ui.control.ControlFeedback
import com.milan.b01.ui.control.controlFeedback

/**
 * 首页的两种反馈面：顶部提示条与持久提示卡分开取，避免一条“结果确认中”把另一条待确认卡顶掉。
 *
 * 数据来自 [HomeUiState] 的在途/待确认/结果文案字段，词统一由
 * [com.milan.b01.ui.control.ControlFeedbackCopy] 输出；在途相位带上 [pendingAtMs]，
 * 与小组件/磁贴走同一套等待分级。
 */
fun HomeUiState.bannerFeedback(): ControlFeedback? = controlFeedback(
    // 反馈文案只认用户看得懂的字符串，所以在这里把身份转成文案——唯一需要文案的地方。
    running = runningCommand?.wireLabel,
    queued = queuedCommand,
    uncertain = uncertainCommand,
    message = controlMessage,
    failed = controlFailed,
    startedAtMs = pendingAtMs,
)

fun HomeUiState.noticeFeedback(): ControlFeedback? = controlFeedback(
    verification = verification,
    extraCount = verificationExtraCount,
)
