package com.milan.b01.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSpacing
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanDangerContainer
import com.milan.b01.ui.theme.MilanDangerText
import com.milan.b01.ui.theme.MilanTextSize

/**
 * 登录：纯黑底 + 大字号品牌 + 单卡片表单。
 *
 * 视觉上对齐特斯拉 App 的登录页——不放插画、不放阴影，只用字号与留白建立层级，
 * 主操作永远是底部一颗白色实心按钮。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoginScreen(
    modifier: Modifier = Modifier,
    viewModel: LoginViewModel = viewModel(factory = loginViewModelFactory(LocalContext.current)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy = state.sending || state.loggingIn

    // 0.4.31：输入框改用 Compose 的 state-based TextField（TextFieldState）。
    // ViewModel 仍然是唯一事实源：用户输入经 snapshotFlow 推给 ViewModel，ViewModel
    // 清洗（只留数字、截断长度、换号时清空验证码）后的文本再回写到 TextFieldState。
    val phoneField = rememberTextFieldState(state.phone)
    val codeField = rememberTextFieldState(state.smsCode)

    LaunchedEffect(Unit) {
        snapshotFlow { phoneField.text.toString() }.collect { raw ->
            viewModel.onIntent(LoginIntent.PhoneChanged(raw))
            // ViewModel 是同步改状态的，这里立刻取回清洗后的值；不一致说明输入被拒
            // （字母、超长、粘贴的格式符），就地回写，避免输入框里留下脏字符。
            val sanitized = viewModel.state.value.phone
            if (raw != sanitized) phoneField.setTextAndPlaceCursorAtEnd(sanitized)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { codeField.text.toString() }.collect { raw ->
            viewModel.onIntent(LoginIntent.SmsCodeChanged(raw))
            val sanitized = viewModel.state.value.smsCode
            if (raw != sanitized) codeField.setTextAndPlaceCursorAtEnd(sanitized)
        }
    }
    // 换号会由 ViewModel 清空验证码；重新发送验证码也会清空旧码。这类"不是用户敲出来的"
    // 变化必须反向同步回输入框，否则编辑框还留着已经作废的旧码。
    LaunchedEffect(state.phone) {
        if (phoneField.text.toString() != state.phone) {
            phoneField.setTextAndPlaceCursorAtEnd(state.phone)
        }
    }
    LaunchedEffect(state.smsCode) {
        if (codeField.text.toString() != state.smsCode) {
            codeField.setTextAndPlaceCursorAtEnd(state.smsCode)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = MilanSpacing.screen)
            .padding(top = 64.dp, bottom = 40.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MilanSurfaceHigh),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                MilanIcon(MilanIconKind.Car, size = 24.dp, tint = MilanText, strokeWidth = 1.6.dp)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                "MILAN",
                style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 4.sp),
                fontWeight = FontWeight.SemiBold,
                color = MilanText,
            )
        }

        Spacer(Modifier.height(28.dp))
        Text(
            "登录你的零跑账号",
            style = MaterialTheme.typography.displayMedium.copy(fontSize = MilanTextSize.Title, letterSpacing = (-0.5).sp),
            color = MilanText,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "手机号 + 短信验证码，凭据只保存在本机。",
            style = MaterialTheme.typography.bodySmall,
            color = MilanTertiary,
        )

        Spacer(Modifier.height(28.dp))
        MilanCard(padding = 18.dp) {
            OutlinedTextField(
                state = phoneField,
                label = { Text("手机号") },
                placeholder = { Text("11 位手机号", color = MilanTertiary) },
                lineLimits = TextFieldLineLimits.SingleLine,
                enabled = !busy,
                shape = RoundedCornerShape(MilanRadius.field),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MilanSurfaceHigh)
                    .clickable(
                        enabled = !busy && state.phone.isNotBlank(),
                        onClick = { viewModel.onIntent(LoginIntent.SendSms) },
                    )
                    .padding(vertical = 13.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when {
                        state.sending -> "发送中…"
                        state.smsSent -> "重新发送验证码"
                        else -> "发送验证码"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (busy || state.phone.isBlank()) MilanTertiary else MilanText,
                )
            }

            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                state = codeField,
                label = { Text("短信验证码") },
                placeholder = { Text("4–6 位数字", color = MilanTertiary) },
                lineLimits = TextFieldLineLimits.SingleLine,
                enabled = !state.loggingIn,
                shape = RoundedCornerShape(MilanRadius.field),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(18.dp))
        PrimaryButton(
            text = if (state.loggingIn) "登录中…" else "登录",
            enabled = !busy && state.phone.isNotBlank() && state.smsCode.isNotBlank(),
            loading = state.loggingIn,
            onClick = { viewModel.onIntent(LoginIntent.Login()) },
        )

        state.error?.let { error ->
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(MilanRadius.card))
                    .background(MilanDangerContainer)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MilanIcon(MilanIconKind.Close, size = 14.dp, tint = MilanDangerText, strokeWidth = 1.8.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanDangerText,
                )
            }
        }

        if (state.status.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MilanSuccess),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    state.status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanSecondary,
                )
            }
        }

        if (busy) {
            Spacer(Modifier.height(18.dp))
            LoadingIndicator(
                color = MilanPrimary,
                modifier = Modifier.size(24.dp),
            )
        }

        Spacer(Modifier.height(36.dp))
        Text(
            "个人自用客户端 · 接口由零跑官方 App 提供",
            style = MaterialTheme.typography.labelSmall,
            color = MilanTertiary,
        )
    }

    state.challenge?.let { challenge ->
        GeetestCaptchaDialog(
            challenge = challenge,
            onSuccess = { result -> viewModel.onIntent(LoginIntent.Login(result)) },
            onDismiss = { viewModel.onIntent(LoginIntent.DismissChallenge) },
            onError = { message -> viewModel.onIntent(LoginIntent.CaptchaError(message)) },
        )
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MilanPrimary,
    unfocusedBorderColor = MilanBorder,
    focusedLabelColor = MilanPrimary,
    unfocusedLabelColor = MilanTertiary,
    cursorColor = MilanPrimary,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PrimaryButton(
    text: String,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) MilanText else MilanSurfaceHigh)
            .clickable(enabled = enabled && !loading, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            LoadingIndicator(
                color = MilanBackground,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Text(
                text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MilanBackground else MilanTertiary,
            )
        }
    }
}
