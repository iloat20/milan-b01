package com.milan.b01.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.concurrent.ConcurrentHashMap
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
 * 密钥来源：生产是 AndroidKeyStore；单测注入内存实现，专门验证缓存与失效重建。
 */
internal interface SecretKeySource {
    fun loadOrCreate(alias: String): SecretKey

    /** 删除失效密钥；下一次 [loadOrCreate] 会重新生成。 */
    fun delete(alias: String)
}

/**
 * 本机敏感字符串的 AES-256-GCM 封装（密钥在 Android Keystore 中，不可导出）。
 *
 * 两处复用：操作密码（磁贴/小组件后台下发需要）与会话 token（accessToken/refreshToken/signKey）。
 * IV 随机生成并与密文一起 Base64 存放。
 *
 * 密钥按 alias 在进程内缓存：一次登录要封装 7 个字段、下一次快照解 8 个，续期/换车还会再来一组；
 * 以前每次加解密都 `KeyStore.load(null)` + `getEntry`，一组会话读写会白付十几次 JNI 往返。
 * 密钥本身不轮换，缓存没有“过期”语义；只有 Keystore 明确报失效时才清缓存、重建并重试一次。
 */
class KeystoreCipher internal constructor(
    private val keyAlias: String,
    private val keySource: SecretKeySource,
) : StringCipher {

    constructor(keyAlias: String) : this(keyAlias, AndroidKeyStoreSource)

    override fun encrypt(plain: String): String = withKey { key ->
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val payload = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    /** 解密失败直接抛出，由调用方决定回退策略（历史明文 / 视为未设置）。 */
    override fun decrypt(stored: String): String = withKey { key ->
        val payload = Base64.decode(stored, Base64.NO_WRAP)
        require(payload.size > IV_BYTES) { "密文长度不足" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES))
        String(cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES), Charsets.UTF_8)
    }

    /**
     * 取缓存密钥；失效时清掉缓存、删掉 Keystore 条目、重建后再试一次。
     *
     * 只对“密钥失效”重试：`AEADBadTagException`（密文坏了/换了钥）不能重试，
     * 否则会把一次明确的解密失败变成两次网络级无意义尝试。
     */
    private inline fun <T> withKey(block: (SecretKey) -> T): T = try {
        block(cachedKey())
    } catch (e: KeyPermanentlyInvalidatedException) {
        invalidateKey()
        block(cachedKey())
    } catch (e: UnrecoverableKeyException) {
        invalidateKey()
        block(cachedKey())
    }

    /**
     * 取密钥，没有就建一把。
     *
     * 锁必须是**跨实例共享**的：SessionRepository 在首页/数据页/Worker/LoginViewModel
     * 各构造过一次，每个实例都持有自己的 KeystoreCipher(SESSION_KEY_ALIAS)。如果锁只在
     * 实例上，冷启动时两个线程同时首次取 key，会各生成一把新密钥、后生成的把先生成的顶掉，
     * 刚写进去的密文立刻解不开（表现为“登录成功但马上变未登录”）。这里对同一进程内
     * 全部实例串行，并在锁内二次查缓存，确保只生成一把。
     */
    private fun cachedKey(): SecretKey {
        cachedKeys[keyAlias]?.let { return it }
        synchronized(KEY_LOCK) {
            cachedKeys[keyAlias]?.let { return it }
            return keySource.loadOrCreate(keyAlias).also { cachedKeys[keyAlias] = it }
        }
    }

    private fun invalidateKey() {
        synchronized(KEY_LOCK) {
            cachedKeys.remove(keyAlias)
            try {
                keySource.delete(keyAlias)
            } catch (_: Exception) {
                // 删不掉就留着，下次加载时再试；清理失败不能打断登出。
            }
        }
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128

        /** 进程级密钥缓存：alias -> 已加载/已生成的 SecretKey。 */
        private val cachedKeys = ConcurrentHashMap<String, SecretKey>()

        /** 进程级建钥闸门；不同 alias 也共用一把锁，建钥只发生在首次使用，代价可忽略。 */
        private val KEY_LOCK = Any()

        /** 仅测试：清空缓存，避免用例之间互相污染。 */
        internal fun clearKeyCacheForTest() = cachedKeys.clear()
    }
}

/** AndroidKeyStore 实现：加载已有密钥，没有就生成一把不可导出的 AES-256。 */
private object AndroidKeyStoreSource : SecretKeySource {

    override fun loadOrCreate(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun delete(alias: String) {
        KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(alias)
    }

    private const val KEYSTORE = "AndroidKeyStore"
}
