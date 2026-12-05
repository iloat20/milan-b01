package com.milan.b01.domain

/**
 * 桌面重绘事件。
 *
 * P2 之后，控车相位不再走这里：任何镜像写入都以
 * `ControlStateStore.commit` 收尾，提交点直接发出 `Refresh("commit:...")`。
 * 这里只保留镜像之外的信号——车况推送、登出/清缓存、静默结案——由
 * [SurfaceRepaintCoordinator] 统一防抖后重画。
 *
 * 事件不是状态本身：小组件仍从镜像读当前快照。这样事件丢了也只是晚一帧，
 * 不会写出第二份状态。
 */
sealed interface SurfaceEvent {

    /** 车况/裁决结果更新；没有控制相位变化，只是遥测可能变了。 */
    data class Telemetry(val vin: String, val reason: String) : SurfaceEvent

    /** 明确的“重画一次”请求（登出、清缓存、静默结案等）。 */
    data class Refresh(val reason: String) : SurfaceEvent

    /** 清空/换会话后的全量重画；语义上等同 Refresh，单独留着便于日志区分。 */
    data class Reset(val reason: String) : SurfaceEvent
}
