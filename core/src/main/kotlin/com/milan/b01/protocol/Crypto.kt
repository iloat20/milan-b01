package com.milan.b01.protocol

import org.json.JSONObject
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 与零跑 App 协议一致的加密算法：RSA / AES / MD5 / SHA-256 / HMAC-SHA256。
 *
 * **遗留风险**：`md5Short` 与 `encryptOperationPassword` 的 AES-CBC/静态 IV 只为旧网关
 * 兼容而保留，不能用于新链路。风险、补偿控制与关闭条件见
 * `docs/review/2026-11-26-P2-遗留加密风险登记.md`；在 OEM 提供 AEAD 接口并书面接受前，
 * 本类不得新增 MD5/CBC 调用。
 */
object Crypto {

    fun randomDeviceId(): String = UUID.randomUUID().toString().replace("-", "")

    private val secureRandom = java.security.SecureRandom()

    fun randomNonce(): String = (10_000 + secureRandom.nextInt(10_000_000)).toString()

    fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8)).toHex()

    /**
     * 旧链路 signStr：MD5 大写十六进制截取 [8, 24)。
     *
     * 注意：控车操作密码的 AES key/iv **不能**用它。服务端按小写十六进制字节解密，
     * 大小写不同会导致正确密码也报“操作密码不正确”，见 [md5ShortLower]。
     */
    fun md5Short(input: String): String = md5Hex(input).substring(8, 24)

    /**
     * 操作密码 AES key/iv 专用：MD5 小写十六进制截取 [8, 24)。
     *
     * 官方抓包样本验证：小写可解出 8791，大写会因 Padding 非法解不开。
     * 旧链路 signStr 仍用 [md5Short] 的大写形式，两者不能合并。
     */
    fun md5ShortLower(input: String): String = md5HexLower(input).substring(8, 24)

    fun md5HexLower(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8)).toHex()

    fun hmacSha256Hex(key: ByteArray, input: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(input.toByteArray(Charsets.UTF_8)).toHex()
    }

    /** 手机号 RSA(PKCS1) 加密后转 Base64URL 并去掉尾部填充。 */
    fun rsaEncryptPhone(phone: String, publicKeyBase64: String = ProtocolConfig.rsaPublicKey): String {
        val der = Base64.getDecoder().decode(publicKeyBase64.replace("\n", "").trim())
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(phone.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted)
    }

    /** 控车操作密码：AES-128-CBC，key/iv 取 token 前两段的 **小写** md5Short。 */
    fun encryptOperationPassword(password: String, token: String): String {
        val cleanToken = token.trim()
        val effectiveToken = if (cleanToken.length in 32..63) cleanToken + cleanToken else cleanToken
        require(effectiveToken.length >= 64) { "Token 长度不足，无法加密操作密码" }
        val key = md5ShortLower(effectiveToken.substring(0, 32)).toByteArray(Charsets.UTF_8)
        val iv = md5ShortLower(effectiveToken.substring(32, 64)).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return Base64.getEncoder().encodeToString(cipher.doFinal(password.trim().toByteArray(Charsets.UTF_8)))
    }

    /** 新网关 signKey = accessToken 第三段(64url) XOR r2 XOR r3，取最短长度。 */
    fun deriveSignKey(accessToken: String, r2: String, r3: String): ByteArray {
        val parts = accessToken.split(".")
        require(parts.size == 3) { "accessToken 不是三段式 token" }
        val tokenTail = base64UrlDecode(parts[2])
        val r2b = Base64.getDecoder().decode(r2)
        val r3b = Base64.getDecoder().decode(r3)
        val len = minOf(tokenTail.size, r2b.size, r3b.size)
        return ByteArray(len) { i -> (tokenTail[i].toInt() xor r2b[i].toInt() xor r3b[i].toInt()).toByte() }
    }

    fun jwtExpiryMs(token: String): Long {
        val parts = token.split(".")
        if (parts.size != 3) return 0L
        return try {
            val exp = JSONObject(String(base64UrlDecode(parts[1]), Charsets.UTF_8)).optLong("exp")
            if (exp > 0) exp * 1000 else 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun jwtDeviceId(token: String): String? {
        val parts = token.split(".")
        if (parts.size != 3) return null
        return try {
            val payload = String(base64UrlDecode(parts[1]), Charsets.UTF_8)
            Regex("""deviceId:([a-zA-Z0-9_-]+)""").find(payload)?.groupValues?.getOrNull(1)
        } catch (_: Exception) {
            null
        }
    }

    fun base64UrlDecode(input: String): ByteArray {
        var normalized = input.replace('-', '+').replace('_', '/')
        while (normalized.length % 4 != 0) normalized += "="
        return Base64.getDecoder().decode(normalized)
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }
}
