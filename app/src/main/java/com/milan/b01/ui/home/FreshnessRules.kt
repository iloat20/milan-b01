package com.milan.b01.ui.home

/**
 * 车况数据新鲜度。
 *
 * 只描述"这份快照有多旧"，不推断"车辆在线/离线"：车况旧可能是休眠，也可能是网络失败，
 * 两者在协议里分不开。所以文案只说"数据滞后/未更新"，不在线状态不冒充成车辆状态。
 */
enum class FreshnessLevel { FRESH, STALE, SLEEPING, UNKNOWN }

data class Freshness(val level: FreshnessLevel, val text: String)

object FreshnessRules {

    /** 至少 1 分钟才提示"滞后"：15 秒轮询下偶尔一次慢半拍不该弹告警。 */
    const val MIN_STALE_AFTER_MS = 60_000L

    /** 超过这个时间就认为车辆可能已休眠（后台 Worker 也是 15 分钟一轮）。 */
    const val SLEEPING_AFTER_MS = 15 * 60_000L

    /** "滞后"的阈值 = 两倍轮询间隔；轮询调成 120 秒时，2 分钟仍算正常。 */
    fun staleAfterMs(pollSeconds: Int): Long =
        maxOf(MIN_STALE_AFTER_MS, pollSeconds.coerceIn(5, 600).toLong() * 1_000L * 2)

    fun of(capturedAtMs: Long, nowMs: Long, pollSeconds: Int): Freshness {
        if (capturedAtMs <= 0L) return Freshness(FreshnessLevel.UNKNOWN, "未同步")

        val age = (nowMs - capturedAtMs).coerceAtLeast(0L)
        val staleAfter = staleAfterMs(pollSeconds)
        val sleepingAfter = maxOf(SLEEPING_AFTER_MS, staleAfter)
        return when {
            age >= sleepingAfter -> Freshness(FreshnessLevel.SLEEPING, "${ageText(age)}未更新")
            age >= staleAfter -> Freshness(FreshnessLevel.STALE, "数据滞后 ${ageText(age)}")
            age < 5_000L -> Freshness(FreshnessLevel.FRESH, "刚刚更新")
            age < 60_000L -> Freshness(FreshnessLevel.FRESH, "${age / 1_000} 秒前")
            else -> Freshness(FreshnessLevel.FRESH, "${age / 60_000} 分钟前")
        }
    }

    private fun ageText(ageMs: Long): String {
        val seconds = ageMs / 1_000L
        return when {
            seconds < 60 -> "$seconds 秒"
            seconds < 3_600 -> "${seconds / 60} 分钟"
            else -> "${seconds / 3_600} 小时"
        }
    }
}
