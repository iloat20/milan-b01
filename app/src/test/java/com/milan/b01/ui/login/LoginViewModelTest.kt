package com.milan.b01.ui.login

import com.milan.b01.data.AuthRepository
import com.milan.b01.data.AuthResult
import com.milan.b01.data.LoginResult
import com.milan.b01.data.StoredSession
import com.milan.b01.domain.BackgroundTasks
import com.milan.b01.protocol.GeetestChallenge
import com.milan.b01.protocol.GeetestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 登录页 UDF 门禁：界面只发 [LoginIntent]，状态由 ViewModel 收敛。
 *
 * 这些用例不拉 Android/网络，只用假仓储验证“输入过滤、校验拦截、成功/失败/极验
 * 三种结果不会互相覆盖”，防止以后又把 `AuthApi` 和数美 SDK 塞回 ViewModel。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `手机号只保留数字并截到 11 位`() {
        val viewModel = viewModel()

        viewModel.onIntent(LoginIntent.PhoneChanged("138-abc-0013-8000-1234"))

        assertEquals("13800138000", viewModel.state.value.phone)
    }

    @Test
    fun `手机号不合法时不发短信`() {
        val auth = FakeAuthRepository()
        val viewModel = viewModel(auth)

        viewModel.onIntent(LoginIntent.PhoneChanged("138"))
        viewModel.onIntent(LoginIntent.SendSms)

        assertEquals("请输入 11 位手机号", viewModel.state.value.error)
        assertNull(auth.sentPhone)
    }

    @Test
    fun `短信发送成功只改表单状态`() {
        val auth = FakeAuthRepository()
        val viewModel = viewModel(auth)

        viewModel.onIntent(LoginIntent.PhoneChanged("13800138000"))
        viewModel.onIntent(LoginIntent.SendSms)

        assertTrue(viewModel.state.value.smsSent)
        assertEquals("验证码已发送", viewModel.state.value.status)
        assertEquals("13800138000", auth.sentPhone)
        assertFalse(viewModel.state.value.sending)
    }

    @Test
    fun `短信失败把仓储文案透出`() {
        val auth = FakeAuthRepository(smsResult = AuthResult.Failure("短信服务不可用"))
        val viewModel = viewModel(auth)

        viewModel.onIntent(LoginIntent.PhoneChanged("13800138000"))
        viewModel.onIntent(LoginIntent.SendSms)

        assertEquals("短信服务不可用", viewModel.state.value.error)
        assertFalse(viewModel.state.value.smsSent)
    }

    @Test
    fun `登录需要极验时弹挑战而不进入已登录`() {
        val challenge = GeetestChallenge(
            captchaId = "captcha",
            riskType = "login",
            requestId = "request",
            phone = "13800138000",
            smsCode = "123456",
        )
        val auth = FakeAuthRepository(loginResult = LoginResult.Challenge(challenge))
        val viewModel = viewModel(auth)

        enterCredentials(viewModel)
        viewModel.onIntent(LoginIntent.Login())

        assertEquals(challenge, viewModel.state.value.challenge)
        assertEquals("需要完成安全验证", viewModel.state.value.error)
        assertFalse(viewModel.state.value.signedIn)
        assertFalse(viewModel.state.value.loggingIn)
    }

    @Test
    fun `登录成功写入车辆数并排后台刷新`() {
        val auth = FakeAuthRepository(loginResult = LoginResult.SignedIn(2, null))
        val background = FakeBackgroundTasks()
        val viewModel = viewModel(auth, background)

        enterCredentials(viewModel)
        viewModel.onIntent(LoginIntent.Login())

        assertTrue(viewModel.state.value.signedIn)
        assertEquals(2, viewModel.state.value.vehicleCount)
        assertEquals("登录成功，可读取 2 台车辆", viewModel.state.value.status)
        assertTrue(background.scheduleApplied)
    }

    @Test
    fun `登录成功但车辆列表失败不回滚登录`() {
        val auth = FakeAuthRepository(loginResult = LoginResult.SignedIn(null, "车辆列表超时"))
        val viewModel = viewModel(auth)

        enterCredentials(viewModel)
        viewModel.onIntent(LoginIntent.Login())

        assertTrue(viewModel.state.value.signedIn)
        assertNull(viewModel.state.value.vehicleCount)
        assertEquals("登录成功，但车辆列表读取失败：车辆列表超时", viewModel.state.value.status)
    }

    @Test
    fun `登录失败保留表单并显示仓储文案`() {
        val auth = FakeAuthRepository(loginResult = LoginResult.Failure("账号或验证码错误"))
        val viewModel = viewModel(auth)

        enterCredentials(viewModel)
        viewModel.onIntent(LoginIntent.Login())

        assertEquals("账号或验证码错误", viewModel.state.value.error)
        assertFalse(viewModel.state.value.signedIn)
        assertFalse(viewModel.state.value.loggingIn)
        assertEquals("13800138000", viewModel.state.value.phone)
    }

    @Test
    fun `重新获取验证码会清掉旧码并提示使用最新码`() {
        val auth = FakeAuthRepository()
        val viewModel = viewModel(auth)

        enterCredentials(viewModel)
        viewModel.onIntent(LoginIntent.SendSms)
        assertEquals("验证码已发送", viewModel.state.value.status)

        viewModel.onIntent(LoginIntent.SendSms)

        assertEquals("验证码已重新发送，请使用最新验证码", viewModel.state.value.status)
        assertEquals("", viewModel.state.value.smsCode)
        assertTrue(viewModel.state.value.smsSent)
    }

    @Test
    fun `换手机号会作废旧号的发送状态与验证码`() {
        val viewModel = viewModel()

        enterCredentials(viewModel)
        viewModel.onIntent(LoginIntent.SendSms)
        assertTrue(viewModel.state.value.smsSent)

        viewModel.onIntent(LoginIntent.PhoneChanged("13900139000"))

        assertEquals("13900139000", viewModel.state.value.phone)
        assertFalse(viewModel.state.value.smsSent)
        assertEquals("", viewModel.state.value.smsCode)
        assertEquals("", viewModel.state.value.status)
        assertFalse(viewModel.state.value.sending)
    }

    private fun enterCredentials(viewModel: LoginViewModel) {
        viewModel.onIntent(LoginIntent.PhoneChanged("13800138000"))
        viewModel.onIntent(LoginIntent.SmsCodeChanged("123456"))
    }

    private fun viewModel(
        auth: FakeAuthRepository = FakeAuthRepository(),
        background: FakeBackgroundTasks = FakeBackgroundTasks(),
    ): LoginViewModel = LoginViewModel(auth, background)

    private class FakeAuthRepository(
        private val smsResult: AuthResult<Unit> = AuthResult.Success(Unit),
        private val loginResult: LoginResult = LoginResult.Failure("未配置"),
    ) : AuthRepository {

        override val session = MutableStateFlow<StoredSession?>(null)

        var sentPhone: String? = null
            private set

        override suspend fun sendSms(phone: String): AuthResult<Unit> {
            sentPhone = phone
            return smsResult
        }

        override suspend fun login(
            phone: String,
            smsCode: String,
            captcha: GeetestResult?,
        ): LoginResult = loginResult
    }

    private class FakeBackgroundTasks : BackgroundTasks {
        var scheduleApplied = false
            private set

        override fun enqueueControl(pendingId: Long, label: String) = Unit

        override fun cancelAllControl() = Unit

        override fun cancelStatusRefresh() = Unit

        override fun refreshStatusNow() = Unit

        override fun refreshStatusSoon(delayMs: Long) = Unit

        override fun applyStatusSchedule() {
            scheduleApplied = true
        }
    }
}
