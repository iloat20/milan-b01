package com.milan.b01.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.data.AuthRepository
import com.milan.b01.data.AuthResult
import com.milan.b01.data.LoginResult
import com.milan.b01.domain.BackgroundTasks
import com.milan.b01.protocol.GeetestChallenge
import com.milan.b01.protocol.GeetestResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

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

/** 登录页的全部用户意图。界面只描述“发生了什么”，校验与网络由 ViewModel 一处决定。 */
sealed interface LoginIntent {
    data class PhoneChanged(val value: String) : LoginIntent
    data class SmsCodeChanged(val value: String) : LoginIntent
    data object SendSms : LoginIntent
    data class Login(val captcha: GeetestResult? = null) : LoginIntent
    data object DismissChallenge : LoginIntent
    data class CaptchaError(val message: String) : LoginIntent
}

/**
 * 登录页 ViewModel：只依赖 [AuthRepository] 与 [BackgroundTasks]。
 *
 * `AuthApi`、数美 SDK、`SessionRepository` 都不再进入 UI 层；登录成功后的会话落盘、
 * 车辆列表读取由仓储完成。本类只维护不可变 [LoginUiState] 与表单代次栅栏。
 */
class LoginViewModel(
    private val auth: AuthRepository,
    private val backgroundTasks: BackgroundTasks,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    /** 表单被登出清空的代次；在途短信/登录请求返回后不能把结果写回新表单。 */
    private var formEpoch = 0L

    init {
        // 登录页跟着 Activity 存活。退出登录后如果不清表单，下一位用户会看到
        // 上一位用户的手机号和验证码；只在“有会话 -> 无会话”的跳变时清，避免冷启动
        // DataStore 还没读出会话时把用户正在输入的内容抹掉。
        viewModelScope.launch {
            var hadSession = false
            try {
                auth.session.collect { stored ->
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

    /** 登录页唯一入口。 */
    fun onIntent(intent: LoginIntent) {
        when (intent) {
            is LoginIntent.PhoneChanged -> {
                _state.value = _state.value.copy(
                    phone = intent.value.filter(Char::isDigit).take(11),
                    error = null,
                )
            }

            is LoginIntent.SmsCodeChanged -> {
                _state.value = _state.value.copy(
                    smsCode = intent.value.filter(Char::isDigit).take(8),
                    error = null,
                )
            }

            LoginIntent.SendSms -> sendSms()

            is LoginIntent.Login -> login(intent.captcha)

            LoginIntent.DismissChallenge -> {
                _state.value = _state.value.copy(challenge = null)
            }

            is LoginIntent.CaptchaError -> {
                _state.value = _state.value.copy(error = "安全验证失败：${intent.message}")
            }
        }
    }

    private fun sendSms() {
        val current = _state.value
        if (!current.phone.matches(PHONE)) {
            _state.value = current.copy(error = "请输入 11 位手机号")
            return
        }
        _state.value = current.copy(sending = true, error = null, status = "")
        val epoch = formEpoch
        viewModelScope.launch {
            when (val result = auth.sendSms(current.phone)) {
                is AuthResult.Success -> {
                    if (epoch != formEpoch) return@launch
                    _state.value = _state.value.copy(
                        sending = false,
                        smsSent = true,
                        status = "验证码已发送",
                    )
                }

                is AuthResult.Failure -> {
                    if (epoch != formEpoch) return@launch
                    _state.value = _state.value.copy(sending = false, error = result.message)
                }
            }
        }
    }

    private fun login(captcha: GeetestResult?) {
        val current = _state.value
        if (!current.phone.matches(PHONE)) {
            _state.value = current.copy(error = "请输入 11 位手机号")
            return
        }
        if (!current.smsCode.matches(SMS_CODE)) {
            _state.value = current.copy(error = "请输入短信验证码")
            return
        }
        _state.value = current.copy(loggingIn = true, error = null, status = "正在校验登录…")
        val epoch = formEpoch
        viewModelScope.launch {
            when (val result = auth.login(current.phone, current.smsCode, captcha)) {
                is LoginResult.SignedIn -> {
                    if (epoch != formEpoch) return@launch
                    // 后台调度失败不能把已经成功的登录改回失败态，只影响下一次后台刷新。
                    try {
                        backgroundTasks.applyStatusSchedule()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // WorkManager 未初始化不应该反噬已经落盘的登录。
                    }
                    _state.value = _state.value.copy(
                        loggingIn = false,
                        challenge = null,
                        signedIn = true,
                        vehicleCount = result.vehicleCount,
                        status = when {
                            result.vehicleError != null ->
                                "登录成功，但车辆列表读取失败：${result.vehicleError}"

                            else -> "登录成功，可读取 ${result.vehicleCount ?: 0} 台车辆"
                        },
                    )
                }

                is LoginResult.Challenge -> {
                    if (epoch != formEpoch) return@launch
                    _state.value = _state.value.copy(
                        loggingIn = false,
                        status = "",
                        challenge = result.challenge,
                        error = "需要完成安全验证",
                    )
                }

                is LoginResult.Failure -> {
                    if (epoch != formEpoch) return@launch
                    _state.value = _state.value.copy(loggingIn = false, status = "", error = result.message)
                }
            }
        }
    }

    private companion object {
        val PHONE = Regex("^1\\d{10}$")
        val SMS_CODE = Regex("^\\d{4,8}$")
    }
}
