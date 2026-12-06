package com.milan.b01.widget

import android.os.SystemClock
import android.util.Log
import com.milan.b01.domain.SurfaceEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 桌面重绘协调器：所有 [SurfaceEvent] 在这里合并成“最多每 [debounceMs] 一次”重画。
 *
 * 解决的问题不是性能，而是**漏帧**：以前 18 个调用点各自 `refresh()`，谁忘了写、
 * 谁在异常分支提前 return，桌面就停在旧帧。现在调用点只表达“发生了什么”，
 * 统一由这里读最新镜像重画；事件重复/丢失都不会写出第二份状态。
 *
 * 防抖窗口 150ms：足够把“入队→执行中→回执”这类连续事件合成一帧，
 * 又短到用户点完小组件不会觉得图标迟滞。重画失败只记日志，不退出循环：
 * 下一帧车况/事件仍会继续尝试。
 */
class SurfaceRepaintCoordinator(
    private val events: Flow<SurfaceEvent>,
    private val scope: CoroutineScope,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val repaint: suspend () -> Unit,
) {

    private val dirty = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val lock = Any()
    private var worker: Job? = null

    fun start(): SurfaceRepaintCoordinator {
        if (!started.compareAndSet(false, true)) return this
        scope.launch {
            events.collect { event ->
                // 只记事件类型：Telemetry 事件带 VIN，而 release 没有剥离 Log.d
                // （proguard-rules.pro 里没有 assumenosideeffects），VIN 会随 logcat 流出。
                Log.d(TAG, "surface event: ${event::class.simpleName}")
                dirty.set(true)
                synchronized(lock) {
                    if (worker?.isActive != true) {
                        worker = scope.launch { drain() }
                    }
                }
            }
        }
        return this
    }

    /**
     * 先取走 dirty 再延时：延时期间的新事件会把 dirty 重新置 true，
     * 本轮重画结束后会再走一圈，不会把事件吞掉。
     */
    private suspend fun drain() {
        while (true) {
            if (!dirty.getAndSet(false)) {
                // 没有新事件：在锁内确认后再退出，避免“刚判空、事件刚到、worker 已退出”
                // 三件事交错导致事件没人消费。
                synchronized(lock) {
                    if (!dirty.get()) {
                        worker = null
                        return
                    }
                }
                continue
            }
            delay(debounceMs)
            val startedAt = SystemClock.elapsedRealtime()
            try {
                repaint()
                Log.d(TAG, "surface repaint ${SystemClock.elapsedRealtime() - startedAt}ms")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "surface repaint failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "Milan"
        const val DEFAULT_DEBOUNCE_MS = 150L
    }
}
