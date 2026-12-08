package com.milan.b01.data

/**
 * 数据页这次统计的可信来源。
 *
 * 之所以要一个显式标记，而不是"有数据就画"：同一个图表可能来自服务端综合能耗、
 * 也可能来自本地采样反推，两者口径不同（前者含驻车/空调，后者只按 SOC 跌幅折算）。
 * 界面上必须能说清"这屏数字是谁算的"，用户才知道能不能拿去跟别人的车比。
 */
enum class EnergyDataQuality {

    /** 远程成功，且拿到了核心字段（综合能耗或总里程）。 */
    REMOTE_FULL,

    /** 远程成功，但核心字段缺失，只剩趋势/构成/排行这类辅助信息。 */
    REMOTE_PARTIAL,

    /** 远程失败，界面只能靠本地采样。 */
    LOCAL_ONLY,

    /** 远程失败，本地也没有可用采样。 */
    EMPTY,

    ;

    /** 是否处于"服务端口径不可用"的状态。 */
    val isLocalOnly: Boolean
        get() = this == LOCAL_ONLY || this == EMPTY

    /** 是否拿到了可用的服务端报表（完整或部分）。 */
    val isRemote: Boolean
        get() = this == REMOTE_FULL || this == REMOTE_PARTIAL

    /** 一句话来源标签，界面直接显示。 */
    val sourceLabel: String
        get() = when (this) {
            REMOTE_FULL -> "服务端"
            REMOTE_PARTIAL -> "服务端（部分字段缺失）"
            LOCAL_ONLY -> "本地记录"
            EMPTY -> "无数据"
        }
}

/** 本地快照是否真的含有可用于图表的样本。 */
val HistorySnapshot.hasData: Boolean
    get() = sessions.isNotEmpty() ||
        mileageKm != null ||
        sinceCharge != null

/**
 * 判定本屏统计的来源与完整度（纯函数，可脱离 Android 测试）。
 *
 * 规则只有四条，按"远程优先、核心字段优先"的顺序判：
 * 远程成功 + 有核心字段 → 完整；远程成功但只有辅助字段 → 部分；
 * 远程失败 + 本地有样本 → 仅本地；两边都没有 → 空。
 */
fun energyDataQuality(report: EnergyReport?, local: HistorySnapshot?): EnergyDataQuality = when {
    report == null -> if (local?.hasData == true) EnergyDataQuality.LOCAL_ONLY else EnergyDataQuality.EMPTY

    // 0.0 是脏字段/空占位，不是“零电耗”；不能拿它当核心字段齐全。
    report.averageConsumption?.let { it > 0.0 } == true ||
        report.totalMileageKm?.let { it > 0.0 } == true -> EnergyDataQuality.REMOTE_FULL

    else -> EnergyDataQuality.REMOTE_PARTIAL
}
