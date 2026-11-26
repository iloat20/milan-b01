package com.milan.b01.util

import kotlinx.coroutines.CancellationException

/**
 * 明确表示"这里的失败可以忽略"。
 *
 * 直接写 `runCatching { … }` 当语句用时，Kotlin 2.5 会提示未使用返回值；而换成 try/catch
 * 又容易把协程取消一起吞掉。这个包装同时解决两件事：失败静默、取消继续向上抛。
 */
inline fun ignoreFailure(block: () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
    }
}

/**
 * [runCatching] 的安全版本：失败仍返回 [Result.failure]，但协程取消必须重抛。
 *
 * 直接在 suspend 函数里用 `runCatching` 会把 [CancellationException] 变成 failure，
 * 调用方继续发下一段请求，表现为“页面退了/登出了，网络还在跑”。所有 suspend 边界
 * 应优先用这个包装，而不是裸 `runCatching`。
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
