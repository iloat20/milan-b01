package com.milan.b01.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.milan.b01.data.SessionRepository
import com.milan.b01.ui.login.LoginScreen
import com.milan.b01.ui.security.BiometricGate
import com.milan.b01.ui.theme.MilanBackground

private enum class SessionGate { Loading, SignedOut, SignedIn }

/** 根导航：有会话直接进首页，否则显示登录。 */
@Composable
fun MilanRoot() {
    val context = LocalContext.current
    val gate by produceState(SessionGate.Loading, context) {
        val repository = SessionRepository(context)
        repository.session.collect { stored ->
            value = if (stored == null) SessionGate.SignedOut else SessionGate.SignedIn
        }
    }

    Box(Modifier.fillMaxSize().background(MilanBackground)) {
        when (gate) {
            SessionGate.SignedIn -> {
                val settings by produceState(true, context) {
                    com.milan.b01.data.SettingsRepository(context).settings.collect { value = it.biometricEnabled }
                }
                BiometricGate(enabled = settings) { MilanShell() }
            }
            SessionGate.SignedOut -> LoginScreen()
            SessionGate.Loading -> Unit
        }
    }
}
