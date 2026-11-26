package com.milan.b01.data

/**
 * 数据页的窗口统计：只保留可核对的充电会话。
 *
 * 行程里程已从数据页删除：不在刷新时重建没有 UI 出口的 Trip 列表，
 * 也不再在 Stats 里留一个无人读取的 `rangeTripKm`。
 * 充电电量/电费仍需充电枪计量或车端字段，不能用本地 SOC × 电池容量、电价 × 估算电量补出来。
 *
 * 生产数据页的会话由 `HistoryAggregator` 按同一个窗口切好，`DataStats` 只保存引用；
 * 不再提供第二套窗口过滤函数，避免生产路径与测试夹具各维护一份入窗口径。
 */
data class DataStats(
    /** 当前统计窗口（本地记录固定 30 天）内的充电会话。 */
    val rangeSessions: List<ChargeSession> = emptyList(),
)
