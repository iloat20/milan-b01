package probe

import org.junit.Assert.assertEquals
import org.junit.Test

class OldSignerTest {
    @Test
    fun `md5 slice matches golden vector`() {
        val params = mapOf("a" to "1", "b" to "2", "c" to "")
        assertEquals("00155FF7297C6234", OldSigner.sign(params))
    }

    @Test
    fun `md5 hex is uppercase`() {
        assertEquals("4E139FF700155FF7297C623482B6564C", OldSigner.md5Hex("a1b2c"))
    }
}
