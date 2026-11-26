package com.milan.b01.ui.home

import com.milan.b01.ui.control.ControlFeedback
import com.milan.b01.ui.control.controlFeedback

/**
 * 首页的两种反馈面：顶部提示条与持久提示卡分开取，避免一条“结果确认中”把另一条待确认卡顶掉。
 *
 * 数据仍来自 [HomeUiState] 的三个字段（controlMessage / verification / uncertainCommand），
 * 但词统一由 [com.milan.b01.ui.control.ControlFeedbackCopy] 输出。
 */
fun HomeUiState.bannerFeedback(): ControlFeedback? = controlFeedback(
    uncertain = uncertainCommand,
    message = controlMessage,
    failed = controlFailed,
)

fun HomeUiState.noticeFeedback(): ControlFeedback? = controlFeedback(
    verification = verification,
    extraCount = verificationExtraCount,
)
