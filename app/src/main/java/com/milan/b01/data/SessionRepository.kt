package com.milan.b01.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.milan.b01.protocol.Crypto
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.KeystoreCipher
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64

private const val SESSION_KEY_ALIAS = "milan_session"

/**
 * 按真实文件路径缓存 DataStore。`preferencesDataStore` 的进程级委托在
 * Robolectric 多临时目录下会让后启动的测试复用已删除目录，Windows 重命名即
 * 触发 AccessDeniedException；真机只有一个 filesDir，行为与原单例等价。
 */
private val sessionStores = mutableMapOf<File, DataStore<Preferences>>()

private fun sessionStore(file: File): DataStore<Preferences> =
    synchronized(sessionStores) {
        sessionStores.getOrPut(file) {
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                produceFile = { file },
            )
        }
    }

private val Context.sessionDataStore: DataStore<Preferences>
    get() = sessionStore(preferencesDataStoreFile("milan_session"))

/** 会话里的敏感字段；不同字段的旧明文格式不同，不能共用一个“解不开就当明文”的策略。 */
internal enum class SessionSecretKind {
    PHONE,
    ACCOUNT,
    VIN,
    OLD_TOKEN,
    OLD_REFRESH,
    ACCESS_TOKEN,
    GATEWAY_REFRESH,
    SIGN_KEY,
}

/**
 * 会话敏感值的读取策略。
 *
 * `enc:v1:` 密文解不开 → 空（未登录/未设置），绝不把密文当 token。
 * 无前缀旧值先尝试解密；解密失败只接受**格式明确可辨认**的旧明文：
 * - accountId：纯数字；
 * - accessToken：JWT（网关契约明确是 JWT）；
 * - signKey：Base64 且解码后正好 32 字节；
 * - 旧 token/refresh：无空白的 token 字符，长度 8–96；超过 96 的 Base64 blob 按损坏密文拒绝。
 *
 * 这比“所有无前缀值都回落原文”安全：Keystore 失效时，旧密文不会被当成 token；
 * 同时保留了旧版本真的明文落盘时的字段级迁移能力。
 */
internal object SessionSecretCodec {

    private val JWT = Regex("^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$")
    private val PHONE = Regex("^1\\d{10}$")
    private val ACCOUNT = Regex("^\\d{1,32}$")
    private val OPAQUE_TOKEN = Regex("^[A-Za-z0-9._~+/=-]{8,96}$")
    private val VIN = Regex("^[A-Za-z0-9]{11,20}$")

    fun open(value: String, kind: SessionSecretKind, cipher: StringCipher): String {
        if (value.isBlank()) return ""
        if (value.startsWith(ENC_PREFIX)) {
            return runCatching { cipher.decrypt(value.removePrefix(ENC_PREFIX)) }.getOrDefault("")
        }
        val decrypted = runCatching { cipher.decrypt(value) }
        if (decrypted.isSuccess) return decrypted.getOrThrow()
        return legacyPlaintext(value, kind)
    }

    private fun legacyPlaintext(value: String, kind: SessionSecretKind): String = when (kind) {
        SessionSecretKind.PHONE -> value.takeIf { PHONE.matches(it) }.orEmpty()
        SessionSecretKind.ACCOUNT -> value.takeIf { ACCOUNT.matches(it) }.orEmpty()
        SessionSecretKind.VIN -> value.takeIf { VIN.matches(it) }.orEmpty()
        SessionSecretKind.ACCESS_TOKEN -> value.takeIf { JWT.matches(it) }.orEmpty()
        SessionSecretKind.SIGN_KEY -> value.takeIf {
            runCatching { Base64.getDecoder().decode(it).size == 32 }.getOrDefault(false)
        }.orEmpty()
        // 旧链路 token/refresh 可能是 JWT，也可能是短 opaque 串；只接受有明确边界的长度。
        SessionSecretKind.OLD_TOKEN,
        SessionSecretKind.OLD_REFRESH,
        SessionSecretKind.GATEWAY_REFRESH,
        -> value.takeIf { JWT.matches(it) || OPAQUE_TOKEN.matches(it) }.orEmpty()
    }

    private const val ENC_PREFIX = "enc:v1:"
}

/** 持久化登录会话与设备标识。 */
data class StoredSession(
    val phone: String,
    val accountId: String,
    val oldToken: String,
    val oldRefreshToken: String,
    val oldTokenExpired: String,
    val oldTokenObtainedAtMs: Long,
    val deviceId: String,
    val accessToken: String,
    val gatewayRefreshToken: String,
    val signKeyBase64: String,
    val gatewayExpiresAtMs: Long,
    val selectedVin: String = "",
    val selectedCarType: String = "",
    val selectedNickname: String = "",
    /** 登录代次：登录/登出递增，用于识别同账号重登后旧请求的迟到回执。 */
    val sessionEpoch: Long = 0L,
) {
    fun toOldAuth(): OldAuth = OldAuth(
        accountId = accountId,
        token = oldToken,
        refreshToken = oldRefreshToken,
        tokenExpired = oldTokenExpired,
        tokenObtainedAtMs = oldTokenObtainedAtMs,
    )

    fun toGatewayAuth(): GatewayAuth = GatewayAuth(
        accountId = accountId,
        accessToken = accessToken,
        refreshToken = gatewayRefreshToken,
        // 历史/损坏的密文可能不是合法 Base64；这里不能抛 IllegalArgumentException，
        // 否则根导航刚读到 session 就会崩。解不出来按空 signKey 处理，后续请求会正常判失败。
        signKey = runCatching { Base64.getDecoder().decode(signKeyBase64) }
            .getOrDefault(ByteArray(0)),
        expiresAtMs = gatewayExpiresAtMs,
    )
}

class SessionRepository(
    private val context: Context,
    private val cipher: StringCipher = KeystoreCipher(SESSION_KEY_ALIAS),
) {

    /**
     * 凭证类字段（oldToken / refreshToken / accessToken / signKey）落盘前用 Keystore 密钥加密。
     *
     * Preferences DataStore 本身是明文文件，放在应用私有目录只能挡住"正常读"，root 或调试机
     * 可直接读走 token。新增密文带 `enc:v1:` 前缀；加密失败不再回退明文，避免安全承诺失效。
     */
    private fun seal(value: String): String =
        if (value.isBlank()) "" else ENC_PREFIX + cipher.encrypt(value)

    /**
     * 解密；新格式失败一律返回空（session 会判未登录），不再把密文当 token。
     *
     * 兼容历史数据：没有前缀的值先尝试解密，失败后按字段格式决定是否接受旧明文。
     * 具体边界在 [SessionSecretCodec]，不在所有字段上统一 fail-open。
     */
    private fun open(value: String, kind: SessionSecretKind): String =
        SessionSecretCodec.open(value, kind, cipher)

    private object Keys {
        val phone = stringPreferencesKey("phone")
        val accountId = stringPreferencesKey("account_id")
        val oldToken = stringPreferencesKey("old_token")
        val oldRefresh = stringPreferencesKey("old_refresh_token")
        val oldExpired = stringPreferencesKey("old_token_expired")
        val oldObtainedAt = stringPreferencesKey("old_token_obtained_at")
        val deviceId = stringPreferencesKey("device_id")
        val accessToken = stringPreferencesKey("access_token")
        val gatewayRefresh = stringPreferencesKey("gateway_refresh_token")
        val signKey = stringPreferencesKey("sign_key")
        val gatewayExpiresAt = stringPreferencesKey("gateway_expires_at")
        val selectedVin = stringPreferencesKey("selected_vin")
        val selectedCarType = stringPreferencesKey("selected_car_type")
        val selectedNickname = stringPreferencesKey("selected_nickname")
        val sessionEpoch = longPreferencesKey("session_epoch")
    }

    /** 最近一次解密结果；DataStore 的原始值不变时，热路径不再重复做一次 Keystore 解密。 */
    private data class CachedSession(
        val values: Map<Preferences.Key<*>, Any>,
        val session: StoredSession?,
    )

    @Volatile
    private var cachedSession: CachedSession? = null

    val session: Flow<StoredSession?> = context.sessionDataStore.data.map { prefs ->
        decode(prefs)
    }.flowOn(Dispatchers.IO)

    /**
     * 会话的一次性同步快照。
     *
     * 车况刷新、控车和能耗读取每轮都会多次读会话（凭证、切车校验、代次校验），
     * 以前每次都走 `session.first()`，即重新收集 DataStore 并对整组敏感字段做一次解密。
     * 这里按 DataStore 的原始键值对缓存解密结果：登录/登出/换车/续期会改变原始值，
     * 下一次 [snapshot] 自然失效并重新解密；没有变化时只返回同一份不可变 [StoredSession]。
     *
     * 缓存的是磁盘上已经存在的那份值，不延长任何凭证寿命；[session] 流仍用于 UI
     * 连续观察登录状态。
     */
    suspend fun snapshot(): StoredSession? = withContext(Dispatchers.IO) {
        decode(context.sessionDataStore.data.first())
    }

    private fun decode(prefs: Preferences): StoredSession? {
        val values = prefs.asMap()
        cachedSession?.takeIf { it.values == values }?.let { return it.session }
        val accountId = open(prefs[Keys.accountId].orEmpty(), SessionSecretKind.ACCOUNT)
        val oldToken = open(prefs[Keys.oldToken].orEmpty(), SessionSecretKind.OLD_TOKEN)
        val decoded = if (accountId.isBlank() || oldToken.isBlank()) {
            null
        } else {
            StoredSession(
                phone = open(prefs[Keys.phone].orEmpty(), SessionSecretKind.PHONE),
                accountId = accountId,
                oldToken = oldToken,
                oldRefreshToken = open(prefs[Keys.oldRefresh].orEmpty(), SessionSecretKind.OLD_REFRESH),
                oldTokenExpired = prefs[Keys.oldExpired].orEmpty(),
                oldTokenObtainedAtMs = prefs[Keys.oldObtainedAt].orEmpty().toLongOrNull() ?: 0L,
                deviceId = prefs[Keys.deviceId].orEmpty(),
                accessToken = open(prefs[Keys.accessToken].orEmpty(), SessionSecretKind.ACCESS_TOKEN),
                gatewayRefreshToken = open(prefs[Keys.gatewayRefresh].orEmpty(), SessionSecretKind.GATEWAY_REFRESH),
                signKeyBase64 = open(prefs[Keys.signKey].orEmpty(), SessionSecretKind.SIGN_KEY),
                gatewayExpiresAtMs = prefs[Keys.gatewayExpiresAt].orEmpty().toLongOrNull() ?: 0L,
                selectedVin = open(prefs[Keys.selectedVin].orEmpty(), SessionSecretKind.VIN),
                selectedCarType = prefs[Keys.selectedCarType].orEmpty(),
                selectedNickname = prefs[Keys.selectedNickname].orEmpty(),
                sessionEpoch = prefs[Keys.sessionEpoch] ?: 0L,
            )
        }
        cachedSession = CachedSession(values, decoded)
        return decoded
    }

    /** 首次登录/登出后并发调用 deviceId() 时只能生成一次标识。 */
    private val deviceIdMutex = DEVICE_ID_MUTEX

    /** 读取或生成 32 位十六进制设备标识。 */
    suspend fun deviceId(): String = withContext(Dispatchers.IO) {
        deviceIdMutex.withLock {
            val existing = context.sessionDataStore.data.first()[Keys.deviceId].orEmpty()
            if (existing.isNotBlank()) return@withLock existing
            val created = Crypto.randomDeviceId()
            context.sessionDataStore.edit { it[Keys.deviceId] = created }
            created
        }
    }

    suspend fun save(phone: String, old: OldAuth, gateway: GatewayAuth) {
        context.sessionDataStore.edit { prefs ->
            val previousAccount = open(prefs[Keys.accountId].orEmpty(), SessionSecretKind.ACCOUNT)
            // 换号（或首次登录）时必须清掉上一位用户选择的车辆，否则旧 VIN 会在新会话的
            // 第一帧继续显示/被拿去请求车况。同账号重登保留用户已选车辆。
            if (previousAccount.isBlank() || previousAccount != old.accountId) {
                prefs.remove(Keys.selectedVin)
                prefs.remove(Keys.selectedCarType)
                prefs.remove(Keys.selectedNickname)
            }
            // 每次登录递增代次；旧请求即使同账号重登也会被识别为过期回执。
            prefs[Keys.sessionEpoch] = (prefs[Keys.sessionEpoch] ?: 0L) + 1L
            prefs[Keys.phone] = seal(phone)
            prefs[Keys.accountId] = seal(old.accountId)
            prefs[Keys.oldToken] = seal(old.token)
            prefs[Keys.oldRefresh] = seal(old.refreshToken)
            prefs[Keys.oldExpired] = old.tokenExpired
            prefs[Keys.oldObtainedAt] = old.tokenObtainedAtMs.toString()
            prefs[Keys.accessToken] = seal(gateway.accessToken)
            prefs[Keys.gatewayRefresh] = seal(gateway.refreshToken)
            prefs[Keys.signKey] = seal(Base64.getEncoder().encodeToString(gateway.signKey))
            prefs[Keys.gatewayExpiresAt] = gateway.expiresAtMs.toString()
        }
    }

    suspend fun selectVehicle(vin: String, carType: String, nickname: String) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.selectedVin] = seal(vin)
            prefs[Keys.selectedCarType] = carType
            prefs[Keys.selectedNickname] = nickname
        }
    }

    /** 网关续期后写回新 accessToken/refreshToken/signKey。 */
    suspend fun updateGateway(gateway: GatewayAuth, expectedEpoch: Long) {
        context.sessionDataStore.edit { prefs ->
            // 续期是在网络返回后才写回；这期间用户可能已经登出、换号登录，甚至同账号重登。
            // accountId 相同不足以证明还是同一段会话，必须比较登录代次（expectedEpoch）。
            val currentAccount = open(prefs[Keys.accountId].orEmpty(), SessionSecretKind.ACCOUNT)
            val currentEpoch = prefs[Keys.sessionEpoch] ?: 0L
            if (currentAccount.isBlank() || currentAccount != gateway.accountId) return@edit
            if (currentEpoch != expectedEpoch) return@edit
            prefs[Keys.accessToken] = seal(gateway.accessToken)
            prefs[Keys.gatewayRefresh] = seal(gateway.refreshToken)
            prefs[Keys.signKey] = seal(Base64.getEncoder().encodeToString(gateway.signKey))
            prefs[Keys.gatewayExpiresAt] = gateway.expiresAtMs.toString()
        }
    }

    /** 读取该 VIN 上次解析到的 appRegion；进程重启后无需再打一次容易失败的 getCarRoute。 */
    suspend fun appRegion(vin: String): String? = withContext(Dispatchers.IO) {
        context.sessionDataStore.data.first()[appRegionKey(vin)]?.takeIf { it.isNotBlank() }
    }

    suspend fun updateAppRegion(vin: String, appRegion: String) {
        if (vin.isBlank() || appRegion.isBlank()) return
        context.sessionDataStore.edit { it[appRegionKey(vin)] = appRegion }
    }

    /** 偏好键名里不能出现 VIN 明文；哈希只用于稳定定位，不承担保密。 */
    private fun appRegionKey(vin: String) = stringPreferencesKey("app_region_${Crypto.sha256Hex(vin)}")

    /**
     * 一次性把旧版无前缀的会话敏感值迁移成 `enc:v1:` 密文。
     *
     * 迁移前先用 [SessionSecretCodec] 做字段级验证：验证不过的值直接删除，
     * 宁可让用户重新登录，也不把损坏的旧密文继续留在 DataStore 里当 token。
     * 加密失败（Keystore 不可用）时保留原值；读取侧仍会按同一策略 fail-closed。
     */
    suspend fun migrateLegacySecrets() = withContext(Dispatchers.IO) {
        context.sessionDataStore.edit { prefs ->
            // 旧版把 VIN 直接放在 app_region_<VIN> 的键名里；迁移到哈希键后删除旧键，
            // 否则“值是 region”也会把 VIN 永久留在 DataStore 的 key 列表。
            val legacyVin = open(prefs[Keys.selectedVin].orEmpty(), SessionSecretKind.VIN)
            if (legacyVin.isNotBlank()) {
                val legacyRegionKey = stringPreferencesKey("app_region_$legacyVin")
                prefs[legacyRegionKey]?.let { prefs[appRegionKey(legacyVin)] = it }
                prefs.remove(legacyRegionKey)
            }
            val secrets = listOf(
                Keys.phone to SessionSecretKind.PHONE,
                Keys.accountId to SessionSecretKind.ACCOUNT,
                Keys.selectedVin to SessionSecretKind.VIN,
                Keys.oldToken to SessionSecretKind.OLD_TOKEN,
                Keys.oldRefresh to SessionSecretKind.OLD_REFRESH,
                Keys.accessToken to SessionSecretKind.ACCESS_TOKEN,
                Keys.gatewayRefresh to SessionSecretKind.GATEWAY_REFRESH,
                Keys.signKey to SessionSecretKind.SIGN_KEY,
            )
            for ((key, kind) in secrets) {
                val raw = prefs[key] ?: continue
                if (raw.startsWith(ENC_PREFIX)) continue
                val plain = SessionSecretCodec.open(raw, kind, cipher)
                if (plain.isBlank()) {
                    prefs.remove(key)
                    continue
                }
                val sealed = runCatching { ENC_PREFIX + cipher.encrypt(plain) }.getOrNull()
                if (sealed != null) prefs[key] = sealed
            }
        }
    }

    suspend fun clear() {
        context.sessionDataStore.edit { prefs ->
            // 登出也递增代次，并且不删除这个 key：同账号重登后旧请求仍然必须失效。
            prefs[Keys.sessionEpoch] = (prefs[Keys.sessionEpoch] ?: 0L) + 1L
            prefs.remove(Keys.phone)
            prefs.remove(Keys.accountId)
            prefs.remove(Keys.oldToken)
            prefs.remove(Keys.oldRefresh)
            prefs.remove(Keys.oldExpired)
            prefs.remove(Keys.oldObtainedAt)
            // 登出即轮换设备标识：device_id 是跨账号可关联的持久标识，不能留给下一次登录复用。
            prefs.remove(Keys.deviceId)
            prefs.remove(Keys.accessToken)
            prefs.remove(Keys.gatewayRefresh)
            prefs.remove(Keys.signKey)
            prefs.remove(Keys.gatewayExpiresAt)
            prefs.remove(Keys.selectedVin)
            prefs.remove(Keys.selectedCarType)
            prefs.remove(Keys.selectedNickname)
            prefs.asMap().keys
                .filter { it.name.startsWith("app_region_") }
                .forEach { prefs.remove(it) }
        }
    }

    private companion object {
        const val ENC_PREFIX = "enc:v1:"

        /** 跨 SessionRepository 实例共享：不同入口各自 new 一个实例时也不能生成两个 deviceId。 */
        val DEVICE_ID_MUTEX = Mutex()
    }
}
