package com.milan.b01.data

/**
 * 统计逻辑需要的"采样点"视图。
 *
 * :core 是纯 JVM 模块，不能持有 Room 实体（`@Entity` 来自 androidx.room）。所以这里只声明
 * 统计真正读到的字段，由 :app 的 `StatusSample` 实体实现它——这样聚合可以直接吃
 * DAO 返回的实体列表，**不需要**在数据页热路径上再复制一遍对象。
 *
 * `rangeKm` 从 0.3.36 起进入契约：本地行程要显示"耗续航"这个采样事实，仍不拿它
 * 反推电量或电耗；旧数据/测试 fixture 没有该字段时保持 null。
 */
interface SampleView {
    val vin: String
    val atMs: Long
    val soc: Double
    val charging: Boolean
    val odometerKm: Double?
    val rangeKm: Double? get() = null

    /**
     * 记录这条采样时的电池容量；旧数据/测试 fixture 为 null。
     *
     * 当前统计不使用它：本地不把 SOC 增量折算成电量。字段保留只为原始采样可追溯。
     */
    val batteryKwh: Double? get() = null
}

/**
 * 不依赖 Room 的采样实现。
 *
 * 给 :core 自己的单测，以及将来可能出现的 JVM 侧工具（导入 CSV 重算统计）用。
 * 字段顺序与 :app 的 `StatusSample` 保持一致，便于两边对照。
 */
data class Sample(
    override val vin: String,
    override val atMs: Long,
    override val soc: Double,
    override val charging: Boolean = false,
    override val odometerKm: Double? = null,
    /** 表显续航采样；本地行程用它统计续航下降，不反推电量。 */
    override val rangeKm: Double? = null,
    /** 记录时的电池容量；null 表示旧数据。当前统计不使用，保留作原始采样元数据。 */
    override val batteryKwh: Double? = null,
) : SampleView
