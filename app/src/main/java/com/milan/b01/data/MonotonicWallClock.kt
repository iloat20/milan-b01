package com.milan.b01.data

import android.os.SystemClock

/**
 * 进程内「单调校准墙钟」：以 [System.currentTimeMillis] 为墙钟基线，用 [SystemClock.elapsedRealtime] 校准。
 *
 * 墙钟被系统/NTP 前跳（或回拨）时，TTL / 陈旧判定不能跟着误判：前跳会把刚排队的 PENDING
 * 提前判过期、把刚 RUNNING 的判陈旧；回拨已有 `createdAt > nowMs` 守卫。这里在容忍区间内采用
 * 墙钟，超出区间就按「上次墙钟 + 单调增量」给出，保证返回值单调不倒退。
 *
 * 持久化硬 TTL 跨进程重启仍以墙钟为准；本时钟只作用于会话内的 TTL / 陈旧判定入口。
 *
 * @param wallClock 墙钟来源，生产为 [System.currentTimeMillis]。
 * @param elapsedRealtime 单调时钟来源，生产为 [SystemClock.elapsedRealtime]。
 * @param toleranceMs 墙钟与单调增量允许的偏差；超出即判定为时钟跳变。
 */
class MonotonicWallClock(
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    private val toleranceMs: Long = TOLERANCE_MS,
) {
    private var lastWallMs = wallClock()
    private var lastElapsedRealtimeMs = elapsedRealtime()

    /** 当前单调校准后的墙钟毫秒；保证单调、不倒退。 */
    @Synchronized
    fun nowMs(): Long {
        val wall = wallClock()
        val elapsed = elapsedRealtime()
        val delta = (elapsed - lastElapsedRealtimeMs).coerceAtLeast(0L)
        val expected = lastWallMs + delta
        val jumpedForward = wall - expected > toleranceMs
        val rolledBack = wall < lastWallMs
        val next = if (jumpedForward || rolledBack) expected else wall
        lastWallMs = next
        lastElapsedRealtimeMs = elapsed
        return next
    }

    companion object {
        /** 墙钟前跳/回拨容忍区间：1–2s 内的正常波动直接采用墙钟。 */
        const val TOLERANCE_MS = 2_000L

        /**
         * 生产单例；进程内共享一份基线与单调增量。
         *
         * 懒初始化：默认来源是 [SystemClock.elapsedRealtime]，纯 JVM 单测只注入假时钟时
         * 不能因为加载本类就去摸 android.jar 的 stub。
         */
        val system: MonotonicWallClock by lazy { MonotonicWallClock() }
    }
}
