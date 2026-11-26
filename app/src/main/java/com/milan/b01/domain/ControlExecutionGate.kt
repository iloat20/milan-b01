package com.milan.b01.domain

import kotlinx.coroutines.sync.Mutex

/**
 * 进程内唯一的控车发送闸门。
 *
 * 队列行状态能防住“同一行被两个 Worker 执行”，但防不住两个**不同**行同时下发：
 * 一条解锁和一条开后备箱各自是 PENDING，WorkManager 可以并行跑两个 Worker。
 * 车端对并发指令的接受顺序没有保证，门锁/后备箱这类动作必须串行。
 */
object ControlExecutionGate {
    val mutex = Mutex()
}
