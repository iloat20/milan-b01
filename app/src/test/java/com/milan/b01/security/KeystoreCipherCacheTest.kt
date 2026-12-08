package com.milan.b01.security

import java.security.UnrecoverableKeyException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 密钥缓存与失效重建：用内存 [SecretKeySource] 计数，不依赖 AndroidKeyStore provider。
 *
 * 生产路径（`KeyStore.load(null)` + `getEntry`）仍由真机覆盖；这里锁住的是
 * “同 alias 跨实例共用一份、失效时删除并只重建一次”这两条容易写错的语义。
 */
@RunWith(RobolectricTestRunner::class)
class KeystoreCipherCacheTest {

    @Before
    fun clearCache() {
        KeystoreCipher.clearKeyCacheForTest()
    }

    @Test
    fun `same alias shares one cached key across instances`() {
        val source = CountingSource()
        val first = KeystoreCipher("alias", source)
        val second = KeystoreCipher("alias", source)

        val encrypted = first.encrypt("1234")

        assertEquals("1234", second.decrypt(encrypted))
        assertEquals("同 alias 的第二个实例不应再 load 一次", 1, source.loads)
    }

    @Test
    fun `different aliases do not share keys`() {
        val source = CountingSource()

        KeystoreCipher("a", source).encrypt("x")
        KeystoreCipher("b", source).encrypt("x")

        assertEquals("不同 alias 必须各自取钥", 2, source.loads)
    }

    @Test
    fun `unrecoverable key is deleted and rebuilt once`() {
        val source = CountingSource(failFirstLoad = true)
        val cipher = KeystoreCipher("alias", source)

        val encrypted = cipher.encrypt("1234")

        assertEquals("1234", cipher.decrypt(encrypted))
        assertEquals("失效的 Keystore 条目应被删除", 1, source.deletes)
        assertEquals("首次失败 + 重建一次 = 两次加载", 2, source.loads)
    }

    private class CountingSource(private val failFirstLoad: Boolean = false) : SecretKeySource {
        var loads = 0
        var deletes = 0
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        override fun loadOrCreate(alias: String): SecretKey {
            loads++
            if (failFirstLoad && loads == 1) throw UnrecoverableKeyException("模拟 Keystore 失效")
            return key
        }

        override fun delete(alias: String) {
            deletes++
        }
    }
}
