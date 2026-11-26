package com.milan.b01.ui.home

import com.milan.b01.data.AppSettings
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationState
import com.milan.b01.protocol.ControlCommand

/**
 * 首页 UI 状态。
 *
 * 从 `HomeViewModel` 抽出：模型可以被预览/测试直接构造，不必跟着 470 行的
 * 会话与轮询逻辑一起读。
 */
data class HomeUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val vehicle: Vehicle? = null,
    val status: VehicleStatus? = null,
    val error: String? = null,
    val updatedAtMs: Long = 0L,
    /** 首页轮询间隔（秒），用于判断"这份车况有多旧"；跟随"我的 → 首页刷新"设置。 */
    val pollSeconds: Int = AppSettings.DEFAULT_POLL_SECONDS,
    val runningCommand: String? = null,
    val controlMessage: String? = null,
    /** [controlMessage] 是失败文案（红条），而不是排队/待确认等提示（绿条）。 */
    val controlFailed: Boolean = false,
    /**
     * 待裁决的指令名：上一条指令结果未知（进程被杀/页面切走），按钮禁用并显示"结果确认中"。
     * 数据来自 [com.milan.b01.data.StatusMirror]，与小组件/磁贴读的是同一份标记。
     */
    val uncertainCommand: String? = null,
    /**
     * 已发出、但没拿到执行证据的指令。与 [uncertainCommand] 不同：这条确定发出过，
     * 只是车辆没回报执行结果。首页显示持久提示卡，按钮不可点。
     */
    val verification: VerificationState? = null,
    /** 主卡没展示的其他待确认指令数；非 0 时所有控车动作继续禁用。 */
    val verificationExtraCount: Int = 0,
    /** 待输入操作密码后才能下发的指令。 */
    val pendingCommand: ControlCommand? = null,
)
