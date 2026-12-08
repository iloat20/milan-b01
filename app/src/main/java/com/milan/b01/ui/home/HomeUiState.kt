package com.milan.b01.ui.home

import com.milan.b01.data.AppSettings
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationState
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommand

/**
 * 当前这份车况的来源。
 *
 * 只表达“这次页面拿到的数据是从哪来的”，不推断车辆在线/离线：
 * - [CLOUD]：本进程内至少成功拉过一次云端车况（后续变旧由新鲜度说明）；
 * - [CACHE]：冷启动先用本地镜像把页面画出来，网络还没回来或本轮刷新失败。
 *
 * 不把网络失败写成“车辆离线”：协议里分不开休眠、弱网和鉴权失败，
 * 冒充通道状态会让用户去做错误的判断。
 */
enum class HomeStatusSource(val label: String) {
    CLOUD("云端"),
    CACHE("缓存"),
}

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
    /** 当前车况来源；null 表示还没有任何车况（骨架屏/未登录）。 */
    val statusSource: HomeStatusSource? = null,
    /** 首页轮询间隔（秒），用于判断"这份车况有多旧"；跟随"我的 → 首页刷新"设置。 */
    val pollSeconds: Int = AppSettings.DEFAULT_POLL_SECONDS,
    /**
     * 手指已按下、正在读操作密码或启动下发的指令。
     *
     * 与 [runningCommand] 分开：这一小段还没有真正发出 HTTP，但按钮必须立刻进入 busy，
     * 否则弱网/Keystore 首次解密时会出现“点了没反应”的空窗。
     */
    val startingCommand: CommandKey? = null,
    val runningCommand: CommandKey? = null,
    /** 已落库排队、Worker 尚未调度的指令（镜像 queuedLabel）；与 [runningCommand] 同属在途相位。 */
    val queuedCommand: String? = null,
    /** 进入在途相位的本机时刻；只用于等待分级文案，不参与因果证据。 */
    val pendingAtMs: Long = 0L,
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
