package com.milan.b01.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * P2 的核心契约：所有写路径都以 [ControlStateStore.commit] 收尾，
 * 观察者不再依赖调用点“记得发事件”。
 */
@RunWith(RobolectricTestRunner::class)
class ControlStateStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        StatusMirror.clear(context)
        ControlStateStore.resetForTest()
    }

    @Test
    fun `phase write updates observable state and emits cause`() = runBlocking {
        StatusMirror.write(context, StatusSnapshot(vin = "V1", locked = true, updatedAtMs = 1_000L))
        val state = ControlStateStore.state(context)
        assertEquals("V1", state.value?.vin)
        assertEquals(true, state.value?.locked)

        val causes = mutableListOf<String>()
        val job = launch(Dispatchers.Unconfined) {
            ControlStateStore.commits.collect { causes += it.cause }
        }

        StatusMirror.previewControl(context, "解锁", "V1", pendingId = 7L)

        assertEquals(false, state.value?.locked)
        assertTrue("缺少 phase:preview 提交：$causes", causes.contains("phase:preview"))
        job.cancel()
    }

    @Test
    fun `status write and clear also commit`() {
        val state = ControlStateStore.state(context)
        assertNull(state.value)

        StatusMirror.write(context, StatusSnapshot(vin = "V1", locked = false, updatedAtMs = 2_000L))
        assertNotNull(state.value)
        assertEquals(false, state.value?.locked)

        StatusMirror.clear(context)
        assertNull(state.value)
    }

    @Test
    fun `commit carries the same frame the widget reads`() {
        StatusMirror.write(context, StatusSnapshot(vin = "V1", locked = true, updatedAtMs = 1_000L))
        StatusMirror.queueControl(context, "解锁", "V1", pendingId = 9L)

        val state = ControlStateStore.state(context).value
        val peeked = StatusMirror.peek(context)
        assertEquals(state?.toComparable(), peeked?.toComparable())
        assertEquals("解锁", state?.queuedLabel)
    }

    /** 快照含 VerificationState 等值类，这里只比对本用例关心的字段，避免把整份 data class 复制进断言。 */
    private fun StatusSnapshot.toComparable(): List<Any?> = listOf(
        vin,
        locked,
        queuedLabel,
        uncertainLabel,
        controlMessage,
        controlFailed,
        verification,
    )
}
