package com.milan.b01.ui.home

import com.milan.b01.protocol.ControlCommand

/**
 * 首页唯一入口：UI 只描述"发生了什么"，由 [HomeViewModel.onIntent] 决定做什么。
 *
 * 以前 HomeScreen 直接调 `start()/refresh()/control()` 等 8 个方法，哪个按钮能做什么
 * 要看 HomeScreen 的调用点；现在入口收敛成一处，新增动作时先想清楚它属于哪一类，
 * 并发保护（会话语义、代次、启动中占位）仍然只在 ViewModel 内部判断。
 */
sealed interface HomeIntent {

    /** 页面进入 RESUMED：启动轮询。重复调用会被 ViewModel 忽略。 */
    data object Start : HomeIntent

    /** 页面离开 RESUMED：停轮询。 */
    data object Stop : HomeIntent

    /** 下拉刷新 / 点"重试"。会话已登出时忽略。 */
    data object Refresh : HomeIntent

    /** 发起一条控车指令；缺操作密码时 UI 会收到 [HomeUiState.pendingCommand]。 */
    data class Control(val command: ControlCommand) : HomeIntent

    /** 操作密码弹窗确认：保存并立即下发挂起的指令。 */
    data class SubmitOpPassword(val password: String) : HomeIntent

    /** 操作密码弹窗取消：撤掉挂起的指令，不发请求。 */
    data object CancelOpPassword : HomeIntent

    /** 收起控车反馈条（同时清镜像里同一条文案）。 */
    data object DismissControlMessage : HomeIntent

    /** 用户看过"未生效/无法确认"的终态：撤掉提示卡。 */
    data object DismissVerification : HomeIntent
}
