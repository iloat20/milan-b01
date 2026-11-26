package com.milan.b01.ui.home

import com.milan.b01.data.VerificationState
import com.milan.b01.ui.control.ControlFeedbackCopy
import com.milan.b01.ui.control.verificationFeedback

/**
 * 兼容层：首页既有的三个文案函数保留签名，内容统一委托给 [ControlFeedbackCopy]。
 *
 * 这样首页卡片、小组件、磁贴不会再各写一套；现有 HomeControlCopyTest 仍按旧字符串断言，
 * 一旦统一出口改错词，测试会立刻失败。
 */
internal fun verificationTitle(verification: VerificationState): String =
    ControlFeedbackCopy.notice(verificationFeedback(verification))?.title
        ?: "${verification.label}：已发出，待车辆确认"

internal fun verificationBody(verification: VerificationState): String =
    ControlFeedbackCopy.notice(verificationFeedback(verification))?.description.orEmpty()

internal fun verificationActionLabel(verification: VerificationState): String =
    ControlFeedbackCopy.notice(verificationFeedback(verification))?.actionLabel ?: "知道了"
