package com.milan.b01.util

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 重试只保证两件事：瞬态失败能补一次，取消不被吞。 */
class RetryOnFailureTest {

    @Test
    fun `第一次失败第二次成功则返回结果`() = runTest {
        var calls = 0
        val value = retryOnFailure<Int>(attempts = 2, delayMs = 0) {
            calls++
            if (calls == 1) error("transient") else 42
        }
        assertEquals(2, calls)
        assertEquals(42, value)
    }

    @Test
    fun `全部失败返回 null 并逐次上报`() = runTest {
        val attempts = mutableListOf<Int>()
        val value = retryOnFailure<Int>(attempts = 3, delayMs = 0, onFailure = { attempt, _ ->
            attempts += attempt
        }) { error("always") }
        assertNull(value)
        assertEquals(listOf(1, 2, 3), attempts)
    }

    @Test(expected = kotlinx.coroutines.CancellationException::class)
    fun `取消直接抛出不再重试`() = runTest {
        retryOnFailure<Int>(attempts = 3, delayMs = 0) {
            throw kotlinx.coroutines.CancellationException("cancel")
        }
    }
}
