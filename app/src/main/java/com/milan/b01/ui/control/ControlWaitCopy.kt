package com.milan.b01.ui.control

import com.milan.b01.data.StatusSnapshot

/**
 * 等待期分级：按 elapsed = now − 指令点击/下发时刻落进四个时间窗。
 *
 * 窗口边界与总线预算对齐（`CONTROL_TOTAL_TIMEOUT_MS = 90s`）：
 * 0–3s 刚下发，3–30s 多为休眠唤醒，30–90s 等回执，超过预算按未确认兜底。
 */
enum class ControlWaitTier {
    /** 0–3s：指令刚落到通道。 */
    SENDING,

    /** 3–30s：通道已受理，车辆可能在休眠唤醒。 */
    WAKING,

    /** 30–90s：已下发，等车辆回报（总线预算内）。 */
    WAITING_ACK,

    /** 超过 90s 预算，或落到未确认：可能已执行，需要人工复核。 */
    UNCONFIRMED,
}

/**
 * 4 段进度环的展示阶段；只从现有快照相位推导，不改状态机与数据结构。
 *
 * 排队 → 执行中 → 待确认 → 完成，四段；失败/空闲不占进度。
 */
enum class ControlStage {
    /** 已落库排队，Worker 尚未调度。 */
    QUEUED,

    /** 请求正在下发/等回执。 */
    DISPATCHING,

    /** 已发出，等待车辆确认（含结果未知/未确认）。 */
    AWAITING,

    /** 指令已收口确认。 */
    DONE,

    /** 明确失败/未生效等终态。 */
    FAILED,

    /** 空闲，没有在途指令。 */
    IDLE,
}

/** 进度环填充比例：排队 1/4 → 执行 2/4 → 待确认 3/4 → 完成 4/4。 */
val ControlStage.fraction: Float
    get() = when (this) {
        ControlStage.QUEUED -> 0.25f
        ControlStage.DISPATCHING -> 0.5f
        ControlStage.AWAITING -> 0.75f
        ControlStage.DONE -> 1f
        ControlStage.FAILED, ControlStage.IDLE -> 0f
    }

/**
 * 等待时长分级窗口。边界只在这里定一次，首页/小组件/磁贴共用。
 */
object ControlWaitWindows {
    /** 0–3s：正在下发。 */
    const val DISPATCH_MAX_MS = 3_000L

    /**
     * 3–30s：正在唤醒车辆。
     *
     * 30 秒是休眠车被唤醒到能执行指令的典型时长：10 秒就跳进「已下发，等待车辆确认」
     * 会让用户以为指令丢了、开始反复点；30 秒之后确实该由「等待确认 + 可重试」接管，
     * 不再掩饰成「唤醒中」。
     */
    const val WAKE_WINDOW_MS = 30_000L

    /** 30–90s：已下发，等待车辆确认（与总线预算 CONTROL_TOTAL_TIMEOUT_MS 对齐）。 */
    const val AWAIT_MAX_MS = 90_000L

    fun tier(elapsedMs: Long): ControlWaitTier {
        val elapsed = elapsedMs.coerceAtLeast(0L)
        return when {
            elapsed < DISPATCH_MAX_MS -> ControlWaitTier.SENDING
            elapsed < WAKE_WINDOW_MS -> ControlWaitTier.WAKING
            elapsed <= AWAIT_MAX_MS -> ControlWaitTier.WAITING_ACK
            else -> ControlWaitTier.UNCONFIRMED
        }
    }
}

/**
 * 等待期分级文案的唯一词表。
 *
 * [main] 给首页/小组件主行；[short] 给磁贴副标题等窄空间。任何一处想改口径，只改这里。
 */
object ControlWaitCopy {
    const val SENDING = "正在下发"
    const val WAKING = "正在唤醒车辆"
    const val WAITING_ACK = "已下发，等待车辆确认"
    const val UNCONFIRMED = "未确认，可能已执行"

    fun main(tier: ControlWaitTier): String = when (tier) {
        ControlWaitTier.SENDING -> SENDING
        ControlWaitTier.WAKING -> WAKING
        ControlWaitTier.WAITING_ACK -> WAITING_ACK
        ControlWaitTier.UNCONFIRMED -> UNCONFIRMED
    }

    /** 磁贴/单行短词：空间有限，只保留结论。 */
    fun short(tier: ControlWaitTier): String = when (tier) {
        ControlWaitTier.SENDING -> "下发中"
        ControlWaitTier.WAKING -> "唤醒中"
        ControlWaitTier.WAITING_ACK -> "等待确认"
        ControlWaitTier.UNCONFIRMED -> "未确认"
    }
}

/**
 * 反馈当前所处的等待分级；非在途相位返回 null。
 *
 * [nowMs] 可注入便于单测钉边界；默认取本机墙钟。[ControlFeedback.startedAtMs] 为 0
 * （旧路径/快照缺时间戳）时按第一档处理，不把缺时间戳误判成超时。
 */
fun ControlFeedback.waitTier(nowMs: Long = System.currentTimeMillis()): ControlWaitTier? = when (phase) {
    ControlFeedbackPhase.RUNNING -> {
        val elapsed = if (startedAtMs > 0L) nowMs - startedAtMs else 0L
        ControlWaitWindows.tier(elapsed)
    }
    ControlFeedbackPhase.UNCONFIRMED -> ControlWaitTier.UNCONFIRMED
    else -> null
}

/**
 * 同一组反馈在三处表面上的文案结果。
 *
 * 首页取 [homeLine]（提示条优先，其次持久卡标题），小组件取 [widgetLine]，磁贴取 [tileLine]；
 * 三者由同一个 [ControlFeedback] 派生，保证同一时刻对同一快照得出同一套词。
 */
data class SurfaceCopy(
    val homeLine: String?,
    val widgetLine: String?,
    val tileLine: String?,
    val stage: ControlStage,
    val tier: ControlWaitTier?,
    val canRetry: Boolean,
)

/** 反馈 → 三处表面文案的统一门面；测试对照表从这里进。 */
fun ControlFeedback.surfaceCopy(nowMs: Long = System.currentTimeMillis()): SurfaceCopy {
    val notice = ControlFeedbackCopy.notice(this)
    val banner = ControlFeedbackCopy.banner(this, nowMs)
    return SurfaceCopy(
        homeLine = banner?.message ?: notice?.title,
        widgetLine = ControlFeedbackCopy.widgetStatus(this, nowMs),
        tileLine = ControlFeedbackCopy.tileSubtitle(this, nowMs),
        stage = stage,
        tier = waitTier(nowMs),
        canRetry = notice?.canRetry == true,
    )
}

/** 快照 → 反馈 → 三处表面文案；小组件/磁贴/首页共用这一条推导链。 */
fun StatusSnapshot.surfaceCopy(nowMs: Long = System.currentTimeMillis()): SurfaceCopy? =
    controlFeedback()?.surfaceCopy(nowMs)
