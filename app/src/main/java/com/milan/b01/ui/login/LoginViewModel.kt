package com.milan.b01.ui.login

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.data.SessionRepository
import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewaySession
import com.milan.b01.protocol.GeetestChallenge
import com.milan.b01.protocol.GeetestChallengeRequiredException
import com.milan.b01.protocol.GeetestResult
import com.milan.b01.security.DeviceSecurityException
import com.milan.b01.security.ShumeiSecurityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LoginUiState(
    val phone: String = "",
    val smsCode: String = "",
    val sending: Boolean = false,
    val loggingIn: Boolean = false,
    val smsSent: Boolean = false,
    val status: String = "",
    val error: String? = null,
    val challenge: GeetestChallenge? = null,
    val signedIn: Boolean = false,
    val vehicleCount: Int? = null,
)

class LoginViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SessionRepository(application)
    private val api = AuthApi()

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun onPhoneChange(value: String) {
        _state.value = _state.value.copy(phone = value.filter(Char::isDigit).take(11), error = null)
    }

    fun onSmsCodeChange(value: String) {
        _state.value = _state.value.copy(smsCode = value.filter(Char::isDigit).take(8), error = null)
    }

    fun dismissChallenge() {
        _state.value = _state.value.copy(challenge = null)
    }

    /** 极验 WebView 报错时把信息透出到界面上，方便定位是网络还是服务端问题。 */
    fun reportCaptchaError(message: String) {
        _state.value = _state.value.copy(error = "安全验证失败：$message")
    }

    fun sendSms() {
        val current = _state.value
        if (!current.phone.matches(Regex("^1\\d{10}$"))) {
            _state.value = current.copy(error = "请输入 11 位手机号")
            return
        }
        _state.value = current.copy(sending = true, error = null, status = "")
        viewModelScope.launch {
            try {
                val deviceId = repository.deviceId()
                withContext(Dispatchers.IO) { api.sendSms(current.phone, deviceId) }
                _state.value = _state.value.copy(sending = false, smsSent = true, status = "验证码已发送")
            } catch (e: Exception) {
                _state.value = _state.value.copy(sending = false, error = describe(e))
            }
        }
    }

    fun login(captcha: GeetestResult? = null) {
        val current = _state.value
        if (!current.phone.matches(Regex("^1\\d{10}$"))) {
            _state.value = current.copy(error = "请输入 11 位手机号")
            return
        }
        if (!current.smsCode.matches(Regex("^\\d{4,8}$"))) {
            _state.value = current.copy(error = "请输入短信验证码")
            return
        }
        _state.value = current.copy(loggingIn = true, error = null, status = "正在校验登录…")
        viewModelScope.launch {
            try {
                val deviceId = repository.deviceId()
                val session: GatewaySession = withContext(Dispatchers.IO) {
                    ShumeiSecurityManager.initialize(getApplication())
                    val smDeviceId = ShumeiSecurityManager.requireDeviceId()
                    val old = api.login(current.phone, current.smsCode, deviceId, smDeviceId, captcha)
                    GatewaySession(old = old, gateway = api.exchangeGateway(old, deviceId))
                }
                repository.save(current.phone, session.old, session.gateway)
                _state.value = _state.value.copy(
                    loggingIn = false,
                    challenge = null,
                    signedIn = true,
                    status = "登录成功",
                )
                loadVehicleCount()
            } catch (e: GeetestChallengeRequiredException) {
                _state.value = _state.value.copy(
                    loggingIn = false,
                    status = "",
                    challenge = e.challenge,
                    error = "需要完成安全验证",
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(loggingIn = false, status = "", error = describe(e))
            }
        }
    }

    private fun loadVehicleCount() {
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) { repository.session.first() } ?: return@launch
            try {
                val json = withContext(Dispatchers.IO) {
                    api.listVehicles(stored.toOldAuth(), stored.toGatewayAuth(), stored.deviceId)
                }
                val count = Regex("\"vin\"").findAll(json.toString()).count().takeIf { it > 0 }
                _state.value = _state.value.copy(
                    vehicleCount = count,
                    status = "登录成功，可读取 ${count ?: 0} 台车辆",
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(status = "登录成功，但车辆列表读取失败：${describe(e)}")
            }
        }
    }

    private fun describe(e: Exception): String = when (e) {
        is ApiException -> e.message ?: "请求失败"
        is DeviceSecurityException -> e.failure.userMessage
        else -> e.message ?: e.toString()
    }
}
