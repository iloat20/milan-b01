package probe

import java.nio.file.Paths
import java.util.Properties

object LocalProtocolConfig {
    private val properties: Properties = Properties().apply {
        val file = Paths.get("local.properties").toFile()
        if (file.exists()) file.inputStream().use { load(it) }
    }

    val appVersion: String
        get() = properties.getProperty("protocol.appVersion")
            ?.takeIf(String::isNotBlank)
            ?: error("缺少 local.properties: protocol.appVersion")

    val rsaPublicKey: String
        get() = properties.getProperty("protocol.rsaPublicKey")
            ?.takeIf(String::isNotBlank)
            ?: error("缺少 local.properties: protocol.rsaPublicKey")
}
