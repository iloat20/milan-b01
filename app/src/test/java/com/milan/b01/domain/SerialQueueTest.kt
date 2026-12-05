package com.milan.b01.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** 串行队列的两条硬约束：不并发、单条失败不杀死后续任务。 */
class SerialQueueTest {

    @Test
    fun `tasks never overlap`() = runBlocking {
        val queue = SerialQueue("test-serial")
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        val first = launch(Dispatchers.Default) {
            queue.run {
                active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, active.get()) }
                delay(100)
                active.decrementAndGet()
            }
        }
        val second = launch(Dispatchers.Default) {
            queue.run {
                active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, active.get()) }
                active.decrementAndGet()
            }
        }
        first.join()
        second.join()

        assertEquals("同一时刻只允许一个任务", 1, maxActive.get())
    }

    @Test
    fun `a failing task does not kill the queue`() = runBlocking {
        val queue = SerialQueue("test-recovery")
        val executed = java.util.concurrent.atomic.AtomicBoolean(false)

        val failed = runCatching { queue.run<Unit> { error("boom") } }

        assertTrue("失败必须回传给提交者", failed.isFailure)
        queue.run { executed.set(true) }
        assertTrue(executed.get())
    }
}
