package probe

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class JsonRedactorTest {
    @Test
    fun `redacts sensitive values but keeps field names`() {
        val input = Json.parseToJsonElement(
            """{"token":"abc","phone":"13800138000","vin":"L123456789","nested":{"refreshToken":"r"}}"""
        ).jsonObject

        val redacted = redact(input) as JsonObject
        assertEquals("***", redacted["token"]!!.toString().trim('"'))
        assertEquals("***", redacted["phone"]!!.toString().trim('"'))
        assertEquals("***", redacted["vin"]!!.toString().trim('"'))
        assertEquals(
            "***",
            redacted["nested"]!!.jsonObject["refreshToken"]!!.toString().trim('"'),
        )
    }
}
