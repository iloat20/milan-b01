package com.milan.b01.util

import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 进程级作用域：给**没有生命周期**的系统回调用（磁贴的 `TileService.onClick`）。
 *
 * 为什么必须这么写：磁贴点击的回调返回之后，系统不保证进程还活着，而"先落库再入队"
 * 中间有一次磁盘写（Room 插入 + Work 入队）。用 `MainScope()` 之类跟着 Activity 走的作用域，
 * 用户刚点完就切回桌面，这条协程会被取消在半路——结果就是想修的问题（指令丢）照样发生。
 *
 * 只用于几百毫秒内的短任务，不要往里丢长任务：它确实随进程存活，不会自己结束。
 */
object AppScopes {
    private val exceptionHandler = CoroutineExceptionHandler { _, error ->
        // 系统入口没有上层 UI 可以兜底；这里至少不能让默认处理器把进程杀掉。
        Log.e("Milan", "uncaught coroutine in system entry", error)
    }

    val main: CoroutineScope =
        CoroutineScope(SupervisorJob() + exceptionHandler + Dispatchers.Main.immediate)
}
