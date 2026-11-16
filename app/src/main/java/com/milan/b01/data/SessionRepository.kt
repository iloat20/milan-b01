package com.milan.b01.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.milan.b01.protocol.Crypto
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Base64

private val Context.sessionDataStore by preferencesDataStore(name = "milan_session")

/** 持久化登录会话与设备标识。凭证仅保存在应用私有目录。 */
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
        signKey = Base64.getDecoder().decode(signKeyBase64),
        expiresAtMs = gatewayExpiresAtMs,
    )
}

class SessionRepository(private val context: Context) {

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
    }

    val session: Flow<StoredSession?> = context.sessionDataStore.data.map { prefs ->
        val accountId = prefs[Keys.accountId].orEmpty()
        val oldToken = prefs[Keys.oldToken].orEmpty()
        if (accountId.isBlank() || oldToken.isBlank()) return@map null
        StoredSession(
            phone = prefs[Keys.phone].orEmpty(),
            accountId = accountId,
            oldToken = oldToken,
            oldRefreshToken = prefs[Keys.oldRefresh].orEmpty(),
            oldTokenExpired = prefs[Keys.oldExpired].orEmpty(),
            oldTokenObtainedAtMs = prefs[Keys.oldObtainedAt].orEmpty().toLongOrNull() ?: 0L,
            deviceId = prefs[Keys.deviceId].orEmpty(),
            accessToken = prefs[Keys.accessToken].orEmpty(),
            gatewayRefreshToken = prefs[Keys.gatewayRefresh].orEmpty(),
            signKeyBase64 = prefs[Keys.signKey].orEmpty(),
            gatewayExpiresAtMs = prefs[Keys.gatewayExpiresAt].orEmpty().toLongOrNull() ?: 0L,
            selectedVin = prefs[Keys.selectedVin].orEmpty(),
            selectedCarType = prefs[Keys.selectedCarType].orEmpty(),
            selectedNickname = prefs[Keys.selectedNickname].orEmpty(),
        )
    }

    /** 读取或生成 32 位十六进制设备标识。 */
    suspend fun deviceId(): String {
        val existing = context.sessionDataStore.data.first()[Keys.deviceId].orEmpty()
        if (existing.isNotBlank()) return existing
        val created = Crypto.randomDeviceId()
        context.sessionDataStore.edit { it[Keys.deviceId] = created }
        return created
    }

    suspend fun save(phone: String, old: OldAuth, gateway: GatewayAuth) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.phone] = phone
            prefs[Keys.accountId] = old.accountId
            prefs[Keys.oldToken] = old.token
            prefs[Keys.oldRefresh] = old.refreshToken
            prefs[Keys.oldExpired] = old.tokenExpired
            prefs[Keys.oldObtainedAt] = old.tokenObtainedAtMs.toString()
            prefs[Keys.accessToken] = gateway.accessToken
            prefs[Keys.gatewayRefresh] = gateway.refreshToken
            prefs[Keys.signKey] = Base64.getEncoder().encodeToString(gateway.signKey)
            prefs[Keys.gatewayExpiresAt] = gateway.expiresAtMs.toString()
        }
    }

    suspend fun selectVehicle(vin: String, carType: String, nickname: String) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.selectedVin] = vin
            prefs[Keys.selectedCarType] = carType
            prefs[Keys.selectedNickname] = nickname
        }
    }

    /** 网关续期后写回新 accessToken/refreshToken/signKey。 */
    suspend fun updateGateway(gateway: GatewayAuth) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.accessToken] = gateway.accessToken
            prefs[Keys.gatewayRefresh] = gateway.refreshToken
            prefs[Keys.signKey] = Base64.getEncoder().encodeToString(gateway.signKey)
            prefs[Keys.gatewayExpiresAt] = gateway.expiresAtMs.toString()
        }
    }

    suspend fun clear() {
        context.sessionDataStore.edit { prefs ->
            prefs.remove(Keys.phone)
            prefs.remove(Keys.accountId)
            prefs.remove(Keys.oldToken)
            prefs.remove(Keys.oldRefresh)
            prefs.remove(Keys.oldExpired)
            prefs.remove(Keys.oldObtainedAt)
            prefs.remove(Keys.accessToken)
            prefs.remove(Keys.gatewayRefresh)
            prefs.remove(Keys.signKey)
            prefs.remove(Keys.gatewayExpiresAt)
            prefs.remove(Keys.selectedVin)
            prefs.remove(Keys.selectedCarType)
            prefs.remove(Keys.selectedNickname)
        }
    }
}
