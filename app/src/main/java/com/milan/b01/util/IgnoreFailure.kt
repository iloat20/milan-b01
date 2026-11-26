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
