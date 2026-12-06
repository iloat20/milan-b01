package com.milan.b01.data

/** 控车"已发出、待确认"在界面上的相位。 */
enum class VerificationPhase {
    /** 已发出，等车辆确认。 */
    WAITING,

    /** 窗口耗尽，遥测明确显示目标状态没变。 */
    FAILED,

    /** 窗口耗尽，但该指令没有可对照的遥测（鸣笛/解锁充电枪），无法证明。 */
    UNVERIFIED,
}

/**
 * 一条"已发出、未确认执行"的指令记录。
 *
 * 它不是 success，也不是 failure：是第三种状态。首页据此显示持久提示卡，
 * 小组件/磁贴据此把按钮置灰，直到遥测裁决或窗口耗尽。
 */
data class VerificationState(
    val label: String,
    val phase: VerificationPhase,
    val reason: UnconfirmedReason? = null,
    val sinceMs: Long = 0L,
)

/** 小组件与后台任务共享的最近一次车况快照。 */
data class StatusSnapshot(
    val vin: String = "",
    val name: String = "我的 B01",
    val soc: Int? = null,
    val rangeKm: Int? = null,
    val charging: Boolean = false,
    val chargeState: Int? = null,
    val trunkOpen: Boolean? = null,
    val locked: Boolean? = null,
    val acOn: Boolean? = null,
    val windowOpen: Boolean? = null,
    val sentryOn: Boolean? = null,
    val updatedAtMs: Long = 0L,
    /**
     * 最近一次“控车成功”的时间。
     *
     * 与 [updatedAtMs] 分开：控车成功只翻转控制字段，没有拉整份车况；
     * 小组件用这个时间显示“控车 18:05”，而不是把旧车况时间冒充成刚刚同步。
     */
    val lastControlAtMs: Long = 0L,
    /**
     * 明细字段：首页冷启动时先按缓存把整页画完整，网络回来再校准。
     * 以前只存 SOC/续航/门锁，首帧的胎压、车内温度、档位、总里程只能写"--"。
     */
    val odometerKm: Double? = null,
    val insideTempC: Double? = null,
    val gear: String? = null,
    val tyrePressures: List<Double?> = emptyList(),
    val chargeRemainMinutes: Double? = null,
    val speedKmh: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val error: String? = null,
    /** 正在下发的指令名；非空表示小组件处于"执行中"。 */
    val pendingLabel: String? = null,
    /** 开始下发的时间，用于给"执行中"设超时，避免进程被杀后永久卡住。 */
    val pendingAtMs: Long = 0L,
    /**
     * 已排队但 Worker 还没开始执行的指令名。
     *
     * 与 [pendingLabel] 的区别就是用户看到的两个字：系统入口点完就返回了，
     * 这期间"已排队"是诚实的，"执行中"是骗人的——Worker 可能还没被系统调度起来。
     */
    val queuedLabel: String? = null,
    /**
     * "发了但不知道结果"的指令名。
     *
     * 执行被中断（进程被杀、用户切页导致协程取消）时，请求可能已经到了车端。
     * 这时既不能说"执行中"，也不能说"已取消"——两个都是编出来的结论。
     * 界面显示"结果确认中"，按钮暂时不可点，等一次新鲜车况快照来裁决。
     */
    val uncertainLabel: String? = null,
    /**
     * 已发出、但没拿到执行证据的指令。
     *
     * 与 [uncertainLabel] 的区别：UNCERTAIN 是"不知道发没发出去"，
     * 这里确定发出过（或至少平台已受理），只是车辆没回报执行结果。
     * 界面显示"已发出，待车辆确认"，按钮同样不可点。
     */
    val verification: VerificationState? = null,
    /** 除 [verification] 之外仍在等车辆确认的指令数；用于保持按钮置灰并给出“另有 N 条”。 */
    val verificationExtraCount: Int = 0,
    /** 上一次控车的结果文案（成功/失败原因）。 */
    val controlMessage: String? = null,
    /** [controlMessage] 是否为失败文案；跨进程重启后仍要按红条展示。 */
    val controlFailed: Boolean = false,
    /**
     * 当前展示值叠加的乐观控车效果；null 表示这一帧来自原始遥测。
     *
     * 首页订阅镜像时用它判断“这条锁止/充电翻转是不是桌面点击产生的”，
     * [controlEffectAtMs] 必须晚于首页当前车况的接收时间才允许合并。
     */
    val controlEffect: String? = null,
    val controlEffectAtMs: Long = 0L,
    /**
     * 当前展示相位对应的队列行 id；0 表示老数据/无 id 写入。
     *
     * 对账用：进程重启或 DB 与 SharedPreferences 被分开清理后，用它判断
     * “镜像里画的这一条，还是不是 DB 里最靠前的那一条”。不参与任何文案。
     */
    val activeControlId: Long = 0L,
    /**
     * 本机收到这帧遥测的墙钟时间。
     *
     * 不能拿服务端 `updatedAtMs` 代替：车端时钟可能快/慢几分钟，effect 用本机时间写、
     * 遥测却是服务端时间，直接比较会把“刚解锁”误判成“旧数据”。判断一条 effect
     * 是否还能覆盖这帧数据时，取服务端采集时间与本机接收时间中更早的那个：
     * 只要有一个时间点早于 effect，这帧就有可能是控车之前采集的。
     */
    val receivedAtMs: Long = 0L,
    /**
     * [updatedAtMs] 是否来自服务端采集时间。
     *
     * 服务端没给时间时，[updatedAtMs] 只是本机收到请求的墙钟，不能拿它证明
     * “这帧遥测晚于 effect”；否则每次轮询都会把 60 秒的解锁翻面提前打回旧值。
     */
    val capturedAtSource: CapturedAtSource = CapturedAtSource.SERVER,
)
