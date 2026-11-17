package com.milan.b01.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun LoginScreen(
    modifier: Modifier = Modifier,
    viewModel: LoginViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("MILAN", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text("零跑 B01 个人控车", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(32.dp))

        OutlinedTextField(
            value = state.phone,
            onValueChange = viewModel::onPhoneChange,
            label = { Text("手机号") },
            singleLine = true,
            enabled = !state.sending && !state.loggingIn,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = viewModel::sendSms,
            enabled = !state.sending && !state.loggingIn,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.smsSent) "重新发送验证码" else "发送验证码")
        }

        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = state.smsCode,
            onValueChange = viewModel::onSmsCodeChange,
            label = { Text("短信验证码") },
            singleLine = true,
            enabled = !state.loggingIn,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { viewModel.login() },
            enabled = !state.loggingIn && !state.sending,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("登录")
        }

        Spacer(Modifier.height(24.dp))
        if (state.sending || state.loggingIn) {
            CircularProgressIndicator(Modifier.height(24.dp))
            Spacer(Modifier.height(12.dp))
        }
        if (state.status.isNotBlank()) {
            Text(state.status, style = MaterialTheme.typography.bodyMedium)
        }
        state.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }

    state.challenge?.let { challenge ->
        GeetestCaptchaDialog(
            challenge = challenge,
            onSuccess = { result -> viewModel.login(result) },
            onDismiss = { viewModel.dismissChallenge() },
            onError = { message -> viewModel.reportCaptchaError(message) },
        )
    }
}
