package com.milan.b01.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * D-003 回归：凭证加密失败必须 fail-closed，不能把明文落盘；
 * 带 `enc:v1:` 前缀的密文解不开时必须视为未登录，而不是把密文当 token。
 */
@RunWith(RobolectricTestRunner::class)
class SessionRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private object MemoryCipher : StringCipher {
        override fun encrypt(plain: String): String = "memory:$plain"
        override fun decrypt(stored: String): String = stored.removePrefix("memory:")
    }

    private object BrokenCipher : StringCipher {
        override fun encrypt(plain: String): String = error("Keystore unavailable")
        override fun decrypt(stored: String): String = error("Keystore unavailable")
    }

    // Robolectric 每个测试方法有独立 dataDir（路径含方法名），不需要再建一个
    // DataStore 实例做 clear；两个实例同时写同一个 preferences_pb 会在 Windows
    // 上触发 rename AccessDenied，属于测试隔离问题，不是生产行为。
    @Test
    fun `encryption failure does not write plaintext and leaves user signed out`() = runBlocking {
        val repository = SessionRepository(context, BrokenCipher)
        var failed = false
        runCatching { repository.save("13800000000", oldAuth(), gatewayAuth()) }
            .onFailure { failed = true }

        assertEquals(true, failed)
        assertNull(repository.session.first())
    }

    @Test
    fun `undecryptable prefixed token is treated as signed out`() = runBlocking {
        SessionRepository(context, MemoryCipher).save("13800000000", oldAuth(), gatewayAuth())

        // 模拟 Keystore 密钥失效：所有带前缀的密文都解不开。
        val afterKeyLoss = SessionRepository(context, BrokenCipher)
        assertNull(afterKeyLoss.session.first())
    }

    @Test
    fun `logout rotates the persistent device id`() = runBlocking {
        val repository = SessionRepository(context, MemoryCipher)
        val first = repository.deviceId()

        repository.clear()
        val second = repository.deviceId()

        assertNotEquals(first, second)
    }

    @Test
    fun `session epoch advances on login and logout and survives clear`() = runBlocking {
        val repository = SessionRepository(context, MemoryCipher)
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A"))
        val first = repository.session.first()?.sessionEpoch ?: -1L

        // 同账号再登录一次也必须推进代次，否则旧请求会以为仍属于当前会话。
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A"))
        val second = repository.session.first()?.sessionEpoch ?: -1L
        assertTrue(second > first)

        repository.clear()
        assertNull(repository.session.first())
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A"))
        val afterLogout = repository.session.first()?.sessionEpoch ?: -1L
        assertTrue("登出后重登必须继续推进代次", afterLogout > second)
    }

    @Test
    fun `logged-out repository remembers the last session epoch for late callbacks`() = runBlocking {
        val repository = SessionRepository(context, MemoryCipher)
        repository.save("13800000000", oldAuth(), gatewayAuth())
        val before = repository.session.first()?.sessionEpoch ?: -1L
        repository.clear()
        // 没有公开读 epoch 的接口；用再次登录后的代次证明 clear 没有把它归零。
        repository.save("13800000000", oldAuth(), gatewayAuth())
        val after = repository.session.first()?.sessionEpoch ?: -1L
        assertTrue(after > before + 1)
    }

    @Test
    fun `device id is generated once under concurrent callers`() = runBlocking {
        val repository = SessionRepository(context, MemoryCipher)
        val ids = (1..16).map {
            async(Dispatchers.Default) {
                // 每个入口各自 new 一个实例，验证互斥锁不是实例级摆设。
                SessionRepository(context, MemoryCipher).deviceId()
            }
        }.awaitAll()

        assertEquals("并发首次生成必须只落一个 deviceId", 1, ids.distinct().size)
        assertEquals(repository.deviceId(), ids.first())
    }

    @Test
    fun `changing account clears the previously selected vehicle`() = runBlocking {
        val repository = SessionRepository(context, MemoryCipher)
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A"))
        repository.selectVehicle("LPAB1234567890626", "B01", "我的 B01")
        assertEquals("LPAB1234567890626", repository.session.first()?.selectedVin)

        // 同账号重登保留用户选车。
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A"))
        assertEquals("LPAB1234567890626", repository.session.first()?.selectedVin)

        // 换号后不能把 A 的 VIN/车型/昵称带进 B 的会话。
        repository.save("13900000000", oldAuth(account = "account-B"), gatewayAuth(account = "account-B"))
        val current = repository.session.first()
        assertEquals("", current?.selectedVin)
        assertEquals("", current?.selectedCarType)
        assertEquals("", current?.selectedNickname)
    }

    @Test
    fun `gateway refresh from a previous epoch cannot overwrite a re-login`() = runBlocking {
        val repository = SessionRepository(context, MemoryCipher)
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A"))
        val oldEpoch = repository.session.first()?.sessionEpoch ?: -1L

        // 同账号重新登录：accountId 不变，但 sessionEpoch 必须阻断旧续期回执。
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A", access = "access-new"))
        repository.updateGateway(
            gatewayAuth(account = "account-A", access = "access-old"),
            expectedEpoch = oldEpoch,
        )

        assertEquals("access-new", repository.session.first()?.accessToken)
    }

    @Test
    fun `late gateway refresh from the old account cannot overwrite a new session`() = runBlocking {
        val repository = SessionRepository(context, MemoryCipher)
        repository.save("13800000000", oldAuth(account = "account-A"), gatewayAuth(account = "account-A"))
        repository.clear()
        repository.save(
            "13900000000",
            oldAuth(account = "account-B", token = "B".repeat(64)),
            gatewayAuth(account = "account-B", access = "access-B"),
        )

        // A 账号的续期请求在登出/换号之后才返回：不能把 A 的 accessToken/signKey 写进 B 的会话。
        repository.updateGateway(
            gatewayAuth(account = "account-A", access = "access-A"),
            expectedEpoch = repository.session.first()?.sessionEpoch ?: -1L,
        )

        val current = repository.session.first()
        assertEquals("account-B", current?.accountId)
        assertEquals("access-B", current?.accessToken)
    }

    @Test
    fun `corrupted sign key does not crash when building gateway auth`() {
        val session = StoredSession(
            phone = "13800000000",
            accountId = "account-1",
            oldToken = "T".repeat(64),
            oldRefreshToken = "refresh-old",
            oldTokenExpired = "3600",
            oldTokenObtainedAtMs = 1_700_000_000_000L,
            deviceId = "device",
            accessToken = "access-token",
            gatewayRefreshToken = "gateway-refresh",
            signKeyBase64 = "not-base64%%%",
            gatewayExpiresAtMs = 1_700_003_600_000L,
        )

        // 根导航读到损坏 session 时不能抛 IllegalArgumentException。
        assertEquals(0, session.toGatewayAuth().signKey.size)
    }

    @Test
    fun `snapshot reuses decrypted session and invalidates on vehicle change`() = runBlocking {
        val cipher = object : StringCipher {
            var decrypts = 0
                private set

            override fun encrypt(plain: String): String = "memory:$plain"

            override fun decrypt(stored: String): String {
                decrypts++
                return stored.removePrefix("memory:")
            }
        }
        val repository = SessionRepository(context, cipher)
        repository.save("13800000000", oldAuth(), gatewayAuth())
        val first = repository.snapshot()
        val decryptsAfterFirst = cipher.decrypts

        // DataStore 原始值没变：第二次不再解密，直接返回同一份不可变会话。
        assertEquals(first, repository.snapshot())
        assertEquals(decryptsAfterFirst, cipher.decrypts)

        repository.selectVehicle("TESTVIN0000000002", "B01", "第二台")
        val second = repository.snapshot()
        assertEquals("TESTVIN0000000002", second?.selectedVin)
        assertTrue("换车必须让解密缓存失效", cipher.decrypts > decryptsAfterFirst)

        repository.clear()
        assertNull(repository.snapshot())
    }

    private fun oldAuth(account: String = "account-1", token: String = "T".repeat(64)) = OldAuth(
        accountId = account,
        token = token,
        refreshToken = "refresh-old",
        tokenExpired = "3600",
        tokenObtainedAtMs = 1_700_000_000_000L,
    )

    private fun gatewayAuth(account: String = "account-1", access: String = "access-token") = GatewayAuth(
        accountId = account,
        accessToken = access,
        refreshToken = "gateway-refresh",
        signKey = ByteArray(32) { it.toByte() },
        expiresAtMs = 1_700_003_600_000L,
    )
}
