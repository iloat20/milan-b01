package com.milan.b01.app

import java.util.concurrent.atomic.AtomicInteger

/**
 * 控车前台服务通知的 id 分配器。
 *
 * 以前是 `4100 + counter.incrementAndGet()`：无上限自增，进程内第 1100 次启动就会
 * 走进 [com.milan.b01.notify.VehicleAlertNotifier] 的 id 区间（`5200 + vinPart * 10 + kind`，
 * vinPart 取 `hashCode() and 0x0FFF`，区间 5200..46154）。撞上之后 `startForeground`
 * 会**顶掉**一条已经发出的车况提醒（充电完成/低电量/未关门窗），服务停止时再把它删掉——
 * 用户收到过的提醒就此消失，且没有任何日志能看出发生过。
 *
 * 这里把 id 关在 [BASE] 起的 [WINDOW] 个槽位里循环：区间恒为 4100..5099，
 * 与提醒区间不重叠。循环复用同一 id 对前台通知无害（同一条通知原地更新），
 * 代价只是"两次并发启动可能共用一个 id"，而并发启动本来就由队列单飞挡住。
 */
internal object ControlRunNotificationIds {

    const val BASE = 4100

    /** 槽位数量；`BASE + WINDOW` 必须 <= 车况提醒的起始 id（5200）。 */
    const val WINDOW = 1000

    private val counter = AtomicInteger()

    fun next(): Int = BASE + (counter.getAndIncrement().floorMod(WINDOW))

    private fun Int.floorMod(modulus: Int): Int = Math.floorMod(this, modulus)
}
