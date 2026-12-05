package com.milan.b01.data

/**
 * 上一次通知评估留下的边沿状态。
 *
 * 放在 data 层是因为它要持久化；domain 的规则只消费/返回它，不反向依赖存储实现。
 * 必须按 VIN 保存：后台 Worker 每次都是新进程/新实例，只靠内存会把“充电中”重复提醒一夜。
 */
data class AlertMemory(
    val lastChargeState: Int? = null,
    val lastSecurityFingerprint: String? = null,
    val lowSocNotified: Boolean = false,
)
