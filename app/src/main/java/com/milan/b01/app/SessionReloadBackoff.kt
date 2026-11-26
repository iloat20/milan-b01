package com.milan.b01.app

/**
 * DataStore 会话订阅失败后的退避。
 *
 * 只解决“不要每 1 秒重试一次”：持续损坏/IO 故障时，固定 1 秒会变成永久唤醒源。
 * 指数退避到 60 秒后封顶，仍保留自动恢复能力——用户重新登录写入会话后，下一次
 * 订阅必须能把根导航切回 SignedIn。
 */
internal object SessionReloadBackoff {

    const val INITIAL_MS = 1_000L
    const val MAX_MS = 60_000L
    private const val FACTOR = 2

    /** [failures] 从 1 开始；非正数按首次失败处理。 */
    fun delayFor(failures: Int): Long {
        var delay = INITIAL_MS
        repeat((failures.coerceAtLeast(1) - 1).coerceAtMost(16)) {
            delay = (delay * FACTOR).coerceAtMost(MAX_MS)
        }
        return delay
    }
}
