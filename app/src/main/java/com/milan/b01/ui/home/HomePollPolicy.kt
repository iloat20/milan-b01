package com.milan.b01.ui.home

/**
 * 首页轮询节奏的纯策略。
 *
 * 两个以前会白白打服务端的场景：
 * 1. 用户刚切到后台几秒又回来，`Start` 无条件再拉一次车况——但上一份云端数据还在
 *    一个轮询周期内，应该等剩余时间再拉；
 * 2. 服务端连续失败时仍按 5–600 秒的固定设置反复重试。这里按连续失败次数指数退避，
 *    第一次失败仍按用户设置的间隔，之后 2×/4×/8×，最长 5 分钟。
 *
 * 纯函数便于在 JVM 上钉住边界；真正的协程循环仍在 [HomeViewModel]。
 */
internal object HomePollPolicy {

    /** 失败退避上限。设置本身可能比这更慢（最长 600 秒），此时以设置为准。 */
    const val MAX_BACKOFF_MS = 5 * 60 * 1000L

    private const val MAX_BACKOFF_EXP = 3

    /** 回到前台时要不要立刻拉一次；云端数据仍新鲜就先等剩余时间。 */
    fun shouldLoadNow(
        nowMs: Long,
        updatedAtMs: Long,
        pollSeconds: Int,
        cloudStatus: Boolean,
        failures: Int,
    ): Boolean {
        // 上一轮失败过：回到前台先立即重试一次，不要先睡完整段退避。
        if (failures > 0) return true
        if (!cloudStatus || updatedAtMs <= 0L) return true
        val baseMs = intervalMs(pollSeconds)
        return ageMs(nowMs, updatedAtMs) >= baseMs
    }

    /**
     * 下一次轮询前要等多久。
     *
     * 成功且云端数据还在周期内时返回“剩余时间”，让快速前后台切换不会提前再请求；
     * 失败时返回指数退避；其余情况返回用户设置的轮询间隔。
     */
    fun delayMs(
        nowMs: Long,
        updatedAtMs: Long,
        pollSeconds: Int,
        cloudStatus: Boolean,
        failures: Int,
    ): Long {
        val baseMs = intervalMs(pollSeconds)
        if (failures > 0) {
            // 第 1 次失败仍等一个基础间隔，第 2 次 2×，依此类推；指数上限 8×。
            val exponent = (failures - 1).coerceIn(0, MAX_BACKOFF_EXP)
            val backoff = baseMs * (1L shl exponent)
            return backoff.coerceAtMost(maxOf(baseMs, MAX_BACKOFF_MS))
        }
        if (cloudStatus && updatedAtMs > 0L) {
            val age = ageMs(nowMs, updatedAtMs)
            if (age < baseMs) return baseMs - age
        }
        return baseMs
    }

    private fun intervalMs(pollSeconds: Int): Long =
        pollSeconds.coerceIn(5, 600) * 1000L

    private fun ageMs(nowMs: Long, updatedAtMs: Long): Long =
        (nowMs - updatedAtMs).coerceAtLeast(0L)
}

/**
 * 首页车况请求的进程内单飞闸门。
 *
 * `load` 可能同时来自轮询、下拉刷新和控车后的补拉；以前每一条都会真的发一次 HTTP，
 * 只是靠 `loadToken` 让最后返回的那条写 UI。这里把并发的第二条折叠成“当前结束后再跑一次”：
 * - 第二条不会在第一条还没返回时另开连接；
 * - 如果第二条是用户手动刷新，会保留转圈，并在当前请求结束后立即补跑，避免吞掉点击。
 *
 * 只在主线程使用（HomeViewModel 的协程都在 Main 上恢复），不加锁。
 */
internal class HomeLoadGate {

    private var inFlight = false
    private var queuedShowIndicator: Boolean? = null

    /** 是否已有请求在途。 */
    val isInFlight: Boolean get() = inFlight

    /**
     * @return true 表示调用方现在就应该发请求；false 表示已折叠为“结束后再跑一次”。
     */
    fun begin(showIndicator: Boolean): Boolean {
        if (!inFlight) {
            inFlight = true
            return true
        }
        queuedShowIndicator = (queuedShowIndicator ?: false) || showIndicator
        return false
    }

    /**
     * 当前请求结束。
     *
     * @return 排队中的下一次是否展示刷新指示；null 表示没有排队的请求。
     */
    fun end(): Boolean? {
        inFlight = false
        val next = queuedShowIndicator
        queuedShowIndicator = null
        return next
    }

    /** 离页/登出时丢弃排队的请求；在途请求仍会自然结束。 */
    fun clearQueue() {
        queuedShowIndicator = null
    }
}
