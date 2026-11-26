package com.milan.b01.data

import com.milan.b01.security.StringCipher
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

/** 旧无前缀会话值的字段级策略：明文可迁移，损坏密文必须 fail-closed。 */
class SessionSecretCodecTest {

    private object BrokenCipher : StringCipher {
        override fun encrypt(plain: String): String = error("Keystore unavailable")
        override fun decrypt(stored: String): String = error("Keystore unavailable")
    }

    @Test
    fun `prefixed ciphertext that cannot be decrypted becomes empty`() {
        assertEquals(
            "",
            SessionSecretCodec.open("enc:v1:not-a-real-ciphertext", SessionSecretKind.ACCESS_TOKEN, BrokenCipher),
        )
    }

    @Test
    fun `legacy numeric account and jwt access token remain compatible`() {
        val jwt = "header.eyJzdWIiOiIxIn0.signature"
        assertEquals("1001", SessionSecretCodec.open("1001", SessionSecretKind.ACCOUNT, BrokenCipher))
        assertEquals(jwt, SessionSecretCodec.open(jwt, SessionSecretKind.ACCESS_TOKEN, BrokenCipher))
        assertEquals("", SessionSecretCodec.open("account-1", SessionSecretKind.ACCOUNT, BrokenCipher))
        assertEquals("", SessionSecretCodec.open("T".repeat(64), SessionSecretKind.ACCESS_TOKEN, BrokenCipher))
    }

    @Test
    fun `legacy sign key must decode to exactly 32 bytes`() {
        val key = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        assertEquals(key, SessionSecretCodec.open(key, SessionSecretKind.SIGN_KEY, BrokenCipher))
        assertEquals("", SessionSecretCodec.open("not-base64%%%", SessionSecretKind.SIGN_KEY, BrokenCipher))
        assertEquals(
            "",
            SessionSecretCodec.open(
                Base64.getEncoder().encodeToString(ByteArray(31)),
                SessionSecretKind.SIGN_KEY,
                BrokenCipher,
            ),
        )
    }

    @Test
    fun `legacy opaque token is accepted only within a bounded token shape`() {
        assertEquals("T".repeat(64), SessionSecretCodec.open("T".repeat(64), SessionSecretKind.OLD_TOKEN, BrokenCipher))
        // 旧密文一般明显长于明文 token；超过上限的 Base64 blob 不再被当成合法 token。
        assertEquals("", SessionSecretCodec.open("A".repeat(124), SessionSecretKind.OLD_TOKEN, BrokenCipher))
        assertEquals("", SessionSecretCodec.open("has space token", SessionSecretKind.OLD_TOKEN, BrokenCipher))
    }
}
