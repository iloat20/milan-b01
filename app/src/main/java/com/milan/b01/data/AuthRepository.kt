package com.milan.b01.data

import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GeetestChallenge
import com.milan.b01.protocol.GeetestChallengeRequiredException
import com.milan.b01.protocol.GeetestResult
import com.milan.b01.security.DeviceSecurityException
import com.milan.b01.security.SecurityGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * 登录链路的结果，不把协议异常/数美异常类型漏到 UI。
 *
 * [AuthResult] 用于短信发送；[LoginResult] 用于登录：成功时已经写好本地会话，
 * 失败/需要极验时由仓储统一映射成用户可读文案。
 */
sealed interface AuthResult<out T> {
    data class Success<T>(val value: T) : AuthResult<T>
    data class Failure(val message: String) : AuthResult<Nothing>
}

sealed interface LoginResult {
    /**
     * 登录成功，会话已经落盘。
     *
     * [vehicleCount] 为 `null` 表示车辆列表没有读成功；[vehicleError] 保留失败原因。
     * 车辆列表失败不能回滚登录，否则一个辅助接口会把已写入的会话变成“半登录”。
     */
    data class SignedIn(val vehicleCount: Int?, val vehicleError: String?) : LoginResult

    /** 服务端要求极验；挑战数据交给登录页弹 WebView。 */
    data class Challenge(val challenge: GeetestChallenge) : LoginResult

    data class Failure(val message: String) : LoginResult
}

/**
 * 登录用例的仓储端口。
 *
 * ViewModel 只通过它读会话状态、发短信、登录；`AuthApi`、`SessionRepository` 与
 * 数美 SDK 都在实现层，UI 不 import 任何协议/SDK 类型。
 */
interface AuthRepository {
    val session: Flow<StoredSession?>

    suspend fun sendSms(phone: String): AuthResult<Unit>

    suspend fun login(
        phone: String,
        smsCode: String,
        captcha: GeetestResult? = null,
    ): LoginResult
}

/**
 * 默认实现：协议调用、设备指纹、会话落盘、车辆列表读取都在这里收口。
 *
 * 全部网络/DataStore/SDK 操作切到 [Dispatchers.IO]；调用方（ViewModel）不再自己
 * `withContext(Dispatchers.IO)`，避免“仓储以为在后台、调用方又包一层”的重复切换。
 */
class DefaultAuthRepository(
    private val sessions: SessionRepository,
    private val security: SecurityGateway,
    /**
     * 协议层只在首次真正发短信/登录时才构造：冷启动组装登录仓储时不在主线程建
     * `AuthApi`/`HttpTransport`/`OkHttpClient`。测试可注入计数的提供者验证懒建时机。
     */
    private val apiProvider: () -> AuthApi = { AuthApi() },
    /** 登录后车辆列表解析结果也顺手落能力缓存，系统入口第一次点击就能用上。 */
    private val capabilityStore: VehicleCapabilityStore? = null,
) : AuthRepository {

    private val api: AuthApi by lazy { apiProvider() }

    override val session: Flow<StoredSession?> = sessions.session

    override suspend fun sendSms(phone: String): AuthResult<Unit> = withContext(Dispatchers.IO) {
        try {
            api.session.sendSms(phone, sessions.deviceId())
            AuthResult.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AuthResult.Failure(e.userMessage())
        }
    }

    override suspend fun login(
        phone: String,
        smsCode: String,
        captcha: GeetestResult?,
    ): LoginResult = withContext(Dispatchers.IO) {
        try {
            val deviceId = sessions.deviceId()
            val smDeviceId = security.deviceFingerprint()
            val old = api.session.login(phone, smsCode, deviceId, smDeviceId, captcha)
            val gateway = api.session.exchangeGateway(old, deviceId)
            // 只有旧 token + 网关 token 都拿到才落盘；否则登录页仍应停在未登录态。
            sessions.save(phone, old, gateway)
            readVehicleCount()
        } catch (e: GeetestChallengeRequiredException) {
            LoginResult.Challenge(e.challenge)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoginResult.Failure(e.userMessage())
        }
    }

    /**
     * 车辆列表是登录后的辅助信息：失败只标记 [LoginResult.SignedIn.vehicleError]，
     * 不把已经落盘的会话回滚，也不把登录页变成失败态。
     */
    private suspend fun readVehicleCount(): LoginResult.SignedIn {
        val stored = try {
            sessions.snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return LoginResult.SignedIn(null, "本地会话写入后读取失败")
        return try {
            val json = api.session.listVehicles(stored.toOldAuth(), stored.toGatewayAuth(), stored.deviceId)
            val vehicles = VehicleParser.parse(json)
            capabilityStore?.save(stored.accountId, vehicles)
            val count = vehicles.size.takeIf { it > 0 }
            LoginResult.SignedIn(count, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoginResult.SignedIn(null, e.userMessage())
        }
    }

    private fun Throwable.userMessage(): String = when (this) {
        is ApiException -> message ?: "请求失败"
        is DeviceSecurityException -> failure.userMessage
        else -> message ?: toString()
    }
}
