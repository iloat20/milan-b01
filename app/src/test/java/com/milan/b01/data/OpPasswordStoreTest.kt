package com.milan.b01.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A-001 回归：操作密码的“设置/清除”必须在所有实例间立即一致。
 *
 * Robolectric 没有 AndroidKeyStore provider，这里注入内存 cipher，只验证实例间语义，
 * 不验证 Keystore 本身。
 */
@RunWith(RobolectricTestRunner::class)
class OpPasswordStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private object MemoryCipher : StringCipher {
        override fun encrypt(plain: String): String = "memory:$plain"
        override fun decrypt(stored: String): String = stored.removePrefix("memory:")
    }

    @Test
    fun `password saved by one instance is visible to another`() = runBlocking {
        val writer = OpPasswordStore(context, MemoryCipher)
        val reader = OpPasswordStore(context, MemoryCipher)

        writer.save("123456")

        assertEquals("123456", reader.get())
    }

    @Test
    fun `clear removes the password for instances that cached it earlier`() = runBlocking {
        val first = OpPasswordStore(context, MemoryCipher)
        val second = OpPasswordStore(context, MemoryCipher)

        first.save("old-password")
        assertEquals("old-password", first.get())

        second.clear()

        // 旧实现按实例缓存，first.get() 仍会返回 old-password；现在必须立即失效。
        assertNull(first.get())
        assertNull(second.get())
    }

    @Test
    fun `password reads reuse the saved plaintext instead of decrypting again`() = runBlocking {
        val cipher = object : StringCipher {
            var decrypts = 0
            override fun encrypt(plain: String): String = "memory:$plain"
            override fun decrypt(stored: String): String {
                decrypts++
                return stored.removePrefix("memory:")
            }
        }
        val writer = OpPasswordStore(context, cipher)
        writer.save("cache-probe-123")

        // 另一个实例也必须命中进程级缓存；否则每次控车都会多一次 Keystore 解密。
        val reader = OpPasswordStore(context, cipher)
        assertEquals("cache-probe-123", reader.get())
        assertEquals(0, cipher.decrypts)
    }

    @Test
    fun `blank password is rejected before touching disk`() = runBlocking {
        val store = OpPasswordStore(context, MemoryCipher)
        var rejected = false
        runCatching { store.save("   ") }.onFailure { rejected = true }

        assertEquals(true, rejected)
        assertNull(store.get())
    }
}
