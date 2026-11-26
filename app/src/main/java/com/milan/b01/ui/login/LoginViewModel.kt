package com.milan.b01.ui.login

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.data.VehicleParser
import com.milan.b01.protocol.ApiException
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewaySession
import com.milan.b01.protocol.GeetestChallenge
import com.milan.b01.protocol.GeetestChallengeRequiredException
import com.milan.b01.protocol.GeetestResult
import com.milan.b01.security.DeviceSecurityException
import com.milan.b01.security.ShumeiSecurityManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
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

    private val useCases = AppUseCases.of(application)
    private val repository = useCases.session
    private val api = AuthApi()

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    /** 表单被登出清空的代次；在途短信请求返回后不能把“已发送”写回空表单。 */
    private var formEpoch = 0L

    init {
        // 登录页同样跟着 Activity 存活。退出登录后如果不清表单，下一位用户会看到
        // 上一位用户的手机号和验证码；只在“有会话 -> 无会话”的跳变时清，避免冷启动
        // DataStore 还没读出会话时把用户正在输入的内容抹掉。
        viewModelScope.launch {
            var hadSession = false
            try {
                repository.session.collect { stored ->
                    if (stored != null) {
                        hadSession = true
                    } else if (hadSession) {
                        hadSession = false
                        formEpoch++
                        _state.value = LoginUiState()
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 读取失败时宁可清空表单，也不把上一位用户的输入留在界面上。
                formEpoch++
                _state.value = LoginUiState()
            }
        }
    }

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
        val epoch = formEpoch
        viewModelScope.launch {
            try {
                val deviceId = repository.deviceId()
                withContext(Dispatchers.IO) { api.sendSms(current.phone, deviceId) }
                if (epoch != formEpoch) return@launch
                _state.value = _state.value.copy(sending = false, smsSent = true, status = "验证码已发送")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (epoch != formEpoch) return@launch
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
        val epoch = formEpoch
        viewModelScope.launch {
            try {
                val deviceId = repository.deviceId()
                val session: GatewaySession = withContext(Dispatchers.IO) {
                    ShumeiSecurityManager.initialize(getApplication())
                    val smDeviceId = ShumeiSecurityManager.requireDeviceId()
                    val old = api.login(current.phone, current.smsCode, deviceId, smDeviceId, captcha)
                    GatewaySession(old = old, gateway = api.exchangeGateway(old, deviceId))
                }
                // 登录请求在途时可能已经被登出/清空表单：这一次结果不能再写会话，
                // 否则下一位用户会直接继承上一位用户的登录态。
                if (epoch != formEpoch) return@launch
                repository.save(current.phone, session.old, session.gateway)
                if (epoch != formEpoch) return@launch
                // 登出会 cancelAll 后台刷新；同一进程重新登录时必须把周期任务排回来。
                AppUseCases.of(getApplication()).backgroundTasks.applyStatusSchedule()
                _state.value = _state.value.copy(
                    loggingIn = false,
                    challenge = null,
                    signedIn = true,
                    status = "登录成功",
                )
                loadVehicleCount(epoch)
            } catch (e: GeetestChallengeRequiredException) {
                if (epoch != formEpoch) return@launch
                _state.value = _state.value.copy(
                    loggingIn = false,
                    status = "",
                    challenge = e.challenge,
                    error = "需要完成安全验证",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (epoch != formEpoch) return@launch
                _state.value = _state.value.copy(loggingIn = false, status = "", error = describe(e))
            }
        }
    }

    private fun loadVehicleCount(epoch: Long = formEpoch) {
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) { repository.session.first() } ?: return@launch
            try {
                val json = withContext(Dispatchers.IO) {
                    api.listVehicles(stored.toOldAuth(), stored.toGatewayAuth(), stored.deviceId)
                }
                // 读取期间已经登出/换了表单：旧结果不能把“登录成功”写回新的登录页。
                if (epoch != formEpoch) return@launch
                // 复用 VehicleRepository 的解析：以前用正则数 `"vin"` 出现次数，
                // 响应里多一个 vin 字段就会多数（还算不出车名/车型）。
                val count = VehicleParser.parse(json).size.takeIf { it > 0 }
                _state.value = _state.value.copy(
                    vehicleCount = count,
                    status = "登录成功，可读取 ${count ?: 0} 台车辆",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (epoch != formEpoch) return@launch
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
