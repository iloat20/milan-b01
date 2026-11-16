package probe

import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom

data class ProbeIdentity(val deviceId: String, val smDeviceId: String)

object DeviceIdentity {
    fun loadOrCreate(dir: Path): ProbeIdentity {
        val file = dir.resolve(".probe-device.ids")
        if (Files.exists(file)) {
            val lines = Files.readAllLines(file).map(String::trim).filter(String::isNotEmpty)
            if (lines.size >= 2 && lines[0].matches(HEX_32) && lines[1].matches(HEX_32)) {
                return ProbeIdentity(lines[0], lines[1])
            }
        }
        val created = ProbeIdentity(randomHex32(), randomHex32())
        Files.write(file, listOf(created.deviceId, created.smDeviceId))
        return created
    }

    private fun randomHex32(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private val HEX_32 = Regex("^[0-9a-f]{32}$")
}
