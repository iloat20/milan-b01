package com.milan.b01.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 乐观信号合并的等价性与“点击不复制整表”约束。
 *
 * 这两个断言是一对：overlay 必须在所有 Map 视图上与 LinkedHashMap 合并完全一致，
 * 同时 `get` 不能为了取一个 key 就构造完整 entries。
 */
class SignalOverlayTest {

    @Test
    fun `overlay matches a materialized LinkedHashMap merge`() {
        val base = linkedMapOf<String, String>()
        repeat(200) { base["raw_$it"] = "v$it" }
        val patch = linkedMapOf(
            "driverDoorLockStatus" to "0",
            "raw_7" to "patched",
            "new_signal" to "new",
        )

        val expected = LinkedHashMap<String, String>(base.size + patch.size).apply {
            putAll(base)
            putAll(patch)
        }
        val actual: Map<String, String> = SignalOverlay(base, patch)

        assertEquals(expected, actual)
        assertEquals(expected.size, actual.size)
        assertEquals(expected.keys, actual.keys)
        assertEquals(expected.values.toList(), actual.values.toList())
        assertEquals(expected.entries.toList(), actual.entries.toList())
        assertEquals("patched", actual["raw_7"])
        assertEquals("new", actual["new_signal"])
        assertNull(actual["missing"])
        assertTrue(actual.containsKey("new_signal"))
        assertFalse(actual.containsKey("missing"))
        assertEquals(expected.hashCode(), actual.hashCode())
    }

    @Test
    fun `large optimistic merge keeps every raw key and applies the patch`() {
        val base = linkedMapOf<String, String>()
        repeat(300) { base["raw_$it"] = "v$it" }
        val merged = StatusMapper.optimisticSignals(base, "解锁")

        assertEquals(301, merged.size)
        assertEquals("0", merged["driverDoorLockStatus"])
        assertEquals("v0", merged["raw_0"])
        assertEquals("v299", merged["raw_299"])
        assertEquals(base.keys, merged.keys - "driverDoorLockStatus")
    }

    @Test
    fun `single-key get never materializes the merged entries`() {
        var entriesRead = false
        val base = object : AbstractMap<String, String>() {
            override val entries: Set<Map.Entry<String, String>>
                get() {
                    entriesRead = true
                    return mapOf("raw" to "value").entries
                }

            override fun get(key: String): String? = if (key == "raw") "value" else null

            override fun containsKey(key: String): Boolean = key == "raw"
        }
        val overlay = SignalOverlay(base, mapOf("patched" to "1"))

        assertEquals("1", overlay["patched"])
        assertEquals("value", overlay["raw"])
        assertNull(overlay["missing"])
        assertFalse("点击路径不能触发整表 entries 构造", entriesRead)
    }

    @Test
    fun `small maps keep the plain copy semantics`() {
        val base = mapOf("a" to "1")
        val patch = mapOf("b" to "2")
        val merged = SignalOverlay.merge(base, patch)

        assertEquals(mapOf("a" to "1", "b" to "2"), merged)
        assertFalse("小表不值得引入 overlay 间接层", merged is SignalOverlay)
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `views are read only`() {
        val overlay = SignalOverlay(mapOf("a" to "1"), mapOf("b" to "2"))

        val entries = runCatching {
            (overlay.entries as MutableSet<Map.Entry<String, String>>).clear()
        }
        val keys = runCatching { (overlay.keys as MutableSet<String>).clear() }
        val values = runCatching { (overlay.values as MutableCollection<String>).clear() }

        assertTrue(entries.exceptionOrNull() is UnsupportedOperationException)
        assertTrue(keys.exceptionOrNull() is UnsupportedOperationException)
        assertTrue(values.exceptionOrNull() is UnsupportedOperationException)
    }
}
