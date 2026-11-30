package com.milan.b01.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 可替换的字符串加解密接口：生产用 [KeystoreCipher]，单测可注入内存实现，
 * 避免 Robolectric 缺少 AndroidKeyStore provider 时把测试逼成“只能回退明文”。
 */
interface StringCipher {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String
}

/**
 * 本机敏感字符串的 AES-256-GCM 封装（密钥在 Android Keystore 中，不可导出）。
 *
 * 两处复用：操作密码（磁贴/小组件后台下发需要）与会话 token（accessToken/refreshToken/signKey）。
 * IV 随机生成并与密文一起 Base64 存放。
 */
class KeystoreCipher(private val keyAlias: String) : StringCipher {

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    /** 解密失败直接抛出，由调用方决定回退策略（历史明文 / 视为未设置）。 */
    override fun decrypt(stored: String): String {
        val payload = Base64.decode(stored, Base64.NO_WRAP)
        require(payload.size > IV_BYTES) { "密文长度不足" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES))
        return String(cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES), Charsets.UTF_8)
    }

    /**
     * 取密钥，没有就建一把。
     *
     * 锁必须是**跨实例共享**的：SessionRepository 在首页/数据页/Worker/LoginViewModel
     * 各构造过一次，每个实例都持有自己的 KeystoreCipher(SESSION_KEY_ALIAS)。如果锁只在
     * 实例上，冷启动时两个线程同时首次取 key，会各生成一把新密钥、后生成的把先生成的顶掉，
     * 刚写进去的密文立刻解不开（表现为“登录成功但马上变未登录”）。这里对同一进程内
     * 全部实例串行，并在锁内二次查 KeyStore，确保只生成一把。
     */
    private fun secretKey(): SecretKey = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.let {
            return@synchronized it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128

        /** 进程级建钥闸门；不同 alias 也共用一把锁，建钥只发生在首次使用，代价可忽略。 */
        val KEY_LOCK = Any()
    }
}
