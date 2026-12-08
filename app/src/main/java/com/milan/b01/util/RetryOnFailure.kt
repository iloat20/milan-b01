package com.milan.b01.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 短重试：给“启动器还没把组件绑回来”这类**瞬态**失败一次补救机会。
 *
 * 刻意不做指数退避、不吞 [CancellationException]：调用点都是几百毫秒级的展示动作，
 * 两次尝试已经够用；再重就变成拿电池换一次不确定的重画。
 *
 * @return 成功时的结果；全部失败返回 null（调用方决定要不要记录）
 */
internal suspend fun <T> retryOnFailure(
    attempts: Int = 2,
    delayMs: Long = 250L,
    onFailure: (attempt: Int, error: Exception) -> Unit = { _, _ -> },
    block: suspend () -> T,
): T? {
    require(attempts >= 1) { "attempts 至少为 1" }
    repeat(attempts) { index ->
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailure(index + 1, e)
            if (index < attempts - 1) delay(delayMs)
        }
    }
    return null
}
