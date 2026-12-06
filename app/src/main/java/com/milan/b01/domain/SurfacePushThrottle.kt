package com.milan.b01.domain

/**
 * 桌面推送节流：车况没有实质变化时，最短多久仍然重写一次快照 / 重建 RemoteViews。
 *
 * 抽出来的原因不是"为了小类"，而是原来这段状态住在 UseCase 的实例字段里，
 * 于是组合根被迫承诺"每次调用返回新实例"——否则首页 60 秒的节流窗口会被
 * 后台 Worker 吃掉。状态一旦可见、可注入，这个隐性契约就消失了：
 * 调用方想要多长的窗口，就自己持有一个多长窗口的 throttle。
 *
 * [nowMs] 可注入，节流窗口才能在纯 JVM 上被测。
 */
class SurfacePushThrottle(
    private val minIntervalMs: Long,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    private var lastSignature: String? = null
    private var lastAtMs = 0L

    /**
     * @param force 用户主动刷新时为 true：即使内容和节流窗口都没变，也必须推一次。
     *   下拉刷新是"我现在就要看到最新车况"的明确意图，不能被上一轮轮询留下的
     *   60 秒窗口吞掉；否则首页已经重新取数，桌面却还要等到窗口耗尽。
     * @return true 表示这次应当推送（内容变了、用户强制，或距上次推送已超过窗口）。
     *
     * 同步：首页在主线程轮询、Worker 在后台线程各持一个实例，不存在共享实例的竞争；
     * 加锁只是防御"同一个实例被两个协程同时用"的误用。
     */
    @Synchronized
    fun shouldPush(signature: String, force: Boolean = false): Boolean {
        val now = nowMs()
        val changed = signature != lastSignature
        if (!force && !changed && now - lastAtMs < minIntervalMs) return false
        lastSignature = signature
        lastAtMs = now
        return true
    }
}
