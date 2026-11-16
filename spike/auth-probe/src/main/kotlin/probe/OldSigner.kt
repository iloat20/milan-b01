package probe

import java.security.MessageDigest

object OldSigner {
    fun sign(params: Map<String, String>): String =
        md5Hex(signBase(params)).substring(8, 24)

    fun signBase(params: Map<String, String>): String =
        params.toSortedMap().entries.joinToString("") { (key, value) -> key + value }

    fun md5Hex(value: String): String =
        MessageDigest.getInstance("MD5")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
}
