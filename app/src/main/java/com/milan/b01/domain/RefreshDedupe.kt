package com.milan.b01.domain

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 车况刷新的窗口去重：同一台车在 [windowMs] 内的非强制调用复用上一次结果。
 *
 * 为什么需要：车况有四条触发路径——首页轮询、控车收尾、`StatusRefreshWorker`、
 * 小组件开机/覆盖安装广播。它们经常叠在同一瞬间，重复请求本身不致命，
 * 但两条并发请求里**后返回的旧响应会覆盖先写入的镜像**，桌面于是回退一帧。
 * 串行化 + 窗口复用同时解决重复流量和乱序覆盖。
 *
 * **必须是进程级共享的一个实例**：每个 `RefreshVehicleStatusUseCase` 各建一份只能
 * 串行化自己那一路，首页与后台 Worker 之间仍然是两条并发请求。生产装配由
 * `AppUseCases` 持有一个、注入给所有实例；默认参数只为旧测试保留。
 *
 * 强制调用（下拉刷新）平时永远穿透；如果到达时正好有一次刷新在途，则等它结束后
 * 复用这次**成功**结果——它刚刚取回，就是“现在最新”，再发一次只会让用户多等一轮。
 * 在途是失败结果时不复用，强制调用会真的重试一次。
 */
class RefreshDedupe(
    private val windowMs: Long,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    private val gate = Mutex()
    private var lastResult: VehicleStatusResult? = null
    private var lastVin: String? = null
    private var lastAtMs = 0L

    /**
     * @param vin 调用方已知的目标车（null 表示“由本次刷新自行解析”）
     * @param force true 表示用户此刻就要最新：平时穿透窗口；恰好有在途刷新时等它成功并复用，
     *   在途失败才重新取一次。
     */
    suspend fun run(
        vin: String?,
        force: Boolean,
        block: suspend () -> VehicleStatusResult,
    ): VehicleStatusResult {
        // 进锁前先看有没有人在取：拿到锁后 lastResult 可能已被这次取数刷新。
        val waitedForInflight = gate.isLocked
        return gate.withLock {
            val memo = lastResult
            if (memo != null && lastVin == vin) {
                val reusable = if (force) {
                    waitedForInflight && memo is VehicleStatusResult.Loaded
                } else {
                    nowMs() - lastAtMs <= windowMs
                }
                if (reusable) return@withLock memo
            }
            val result = block()
            lastResult = result
            // 调用方没指定车时，用结果里的车补上，下一轮窗口判断才有依据。
            lastVin = vin ?: (result as? VehicleStatusResult.Loaded)?.snapshot?.vehicle?.vin
            lastAtMs = nowMs()
            result
        }
    }
}
