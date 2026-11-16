package probe

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val sensitiveKeys = listOf(
    "token", "phone", "mobile", "vin", "account", "security", "password", "oppwd", "device",
)

fun redact(element: JsonElement): JsonElement = when (element) {
    is JsonObject -> JsonObject(
        element.mapValues { (key, value) ->
            if (sensitiveKeys.any { key.contains(it, ignoreCase = true) }) {
                JsonPrimitive("***")
            } else {
                redact(value)
            }
        }
    )
    is JsonArray -> JsonArray(element.map(::redact))
    else -> element
}
