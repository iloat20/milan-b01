package com.milan.b01.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * 命名串行队列：同一时刻只跑一个任务，后来的按提交顺序排队。
 *
 * 借鉴 Telegram 的 `DispatchQueue`：把“允许并发”与“必须串行”分开，
 * 而不是用一把全局锁把网络请求和点击准入绑死。控车链路上有两个队列：
 * - `control-admission`：查 activeCount + 插 PENDING + claim，毫秒级；
 * - `control-send`：真正下发 + 等回执，弱网时只挡下一条发送。
 *
 * 与 `Mutex` 的差别：锁在 `withLock` 返回前不会释放；队列在任务体挂起时，
 * 后续任务仍然排队但**调用方可以先返回**（`enqueue` 只等到落库，不等 HTTP）。
 *
 * 任务异常只会回传给提交者，不会杀死 worker：一条控车失败不能把整个队列永久卡死。
 *
 * `run` 保持 open 只为测试：并发用例需要在“任务体已经完成、调用方尚未返回”的窄窗口里
 * 注入确定性闸门，避免用 `delay(...)` 猜时机。
 */
open class SerialQueue(private val name: String) {

    private val tasks = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    private val worker: Job by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (task in tasks) {
                try {
                    task()
                } catch (_: Throwable) {
                    // 任务体自己会把异常交给 CompletableDeferred；这里只防 worker 被
                    // 某个忘记收口的实现带崩。队列必须继续接受下一条控车。
                }
            }
        }
    }

    open suspend fun <T> run(block: suspend () -> T): T {
        // 触发 lazy worker 启动；首个任务提交前不会有人消费 Channel。
        worker
        val result = CompletableDeferred<T>()
        tasks.send {
            try {
                result.complete(block())
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
        return result.await()
    }

    override fun toString(): String = "SerialQueue($name)"
}
