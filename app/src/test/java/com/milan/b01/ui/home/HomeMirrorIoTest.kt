package com.milan.b01.ui.home

import com.milan.b01.data.StatusSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首帧 seed 的读取必须离开调用线程；这是 P1-5 唯一可被 JVM 直接锁住的契约。
 * 不构造整个 `HomeViewModel`，避免把 AppUseCases / DataStore 一起拖进单测。
 */
class HomeMirrorIoTest {

    @Test
    fun `peekOnIo runs peek off the caller thread`() = runBlocking {
        val caller = Thread.currentThread()
        var observed: Thread? = null
        val mirror = object : HomeMirror {
            override val state = MutableStateFlow<StatusSnapshot?>(null)

            override fun peek(): StatusSnapshot? {
                observed = Thread.currentThread()
                return null
            }

            override fun clearControlMessage(vin: String) = Unit

            override fun clearVerification(label: String, vin: String) = Unit
        }

        mirror.peekOnIo()

        val actual = observed
        assertTrue("peek 未被调用", actual != null)
        assertNotSame("peek 仍在调用线程", caller, actual)
    }
}
