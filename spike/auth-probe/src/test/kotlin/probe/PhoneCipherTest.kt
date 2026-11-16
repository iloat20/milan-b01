package probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class PhoneCipherTest {
    private val publicKey: String = KeyPairGenerator.getInstance("RSA").run {
        initialize(1024)
        Base64.getEncoder().encodeToString(generateKeyPair().public.encoded)
    }

    @Test
    fun `rsa output is url safe and unpadded`() {
        val cipher = PhoneCipher.encrypt("13800138000", publicKey)
        assertTrue(cipher.matches(Regex("^[A-Za-z0-9_-]+$")))
        assertEquals(171, cipher.length)
    }

    @Test
    fun `pkcs1 padding produces different ciphertext`() {
        assertNotEquals(
            PhoneCipher.encrypt("13800138000", publicKey),
            PhoneCipher.encrypt("13800138000", publicKey),
        )
    }
}
