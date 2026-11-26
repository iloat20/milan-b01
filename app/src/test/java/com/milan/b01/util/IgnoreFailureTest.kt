package com.milan.b01.util

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1-8：协程取消不能被 runCatching 变成普通 failure。 */
class IgnoreFailureTest {

    @Test
    fun `runCatchingCancellable rethrows cancellation`() {
        val error = runCatching {
            runCatchingCancellable<Unit> {
                throw CancellationException("page left")
            }
        }.exceptionOrNull()

        assertTrue(error is CancellationException)
    }

    @Test
    fun `runCatchingCancellable still captures ordinary failures`() {
        val result = runCatchingCancellable { error("boom") }
        assertEquals("boom", result.exceptionOrNull()?.message)
    }
}
