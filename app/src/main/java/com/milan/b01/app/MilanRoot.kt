package com.milan.b01.app

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.ui.login.LoginScreen
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private enum class SessionGate { Loading, SignedOut, SignedIn }

private const val TAG = "MilanRoot"

/** 根导航：有会话直接进首页，否则显示登录。 */
@Composable
fun MilanRoot() {
    val context = LocalContext.current
    val gate by produceState(SessionGate.Loading, context) {
        val repository = AppUseCases.of(context).session
        // DataStore 的 collect 一旦抛出就结束；如果这里只把 value 降级到 SignedOut 就退出，
        // 用户在登录页成功 save 会话后也没有任何协程再把根导航切回 SignedIn，
        // 只能杀进程重来。因此异常后按指数退避重新订阅，最长 60 秒一次。
        var failures = 0
        while (true) {
            try {
                repository.session.collect { stored ->
                    failures = 0
                    value = if (stored == null) SessionGate.SignedOut else SessionGate.SignedIn
                }
                // 正常返回说明流已结束（例如 DataStore 被关闭）；同样需要重新订阅。
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // DataStore 文件损坏等异常不应让启动永远停在 Loading；降级到登录页，
                // 用户重新登录即可重建会话（corruptionHandler 已负责替换损坏文件）。
                value = SessionGate.SignedOut
                failures++
                val retryDelayMs = SessionReloadBackoff.delayFor(failures)
                Log.w(TAG, "session flow failed (attempt=$failures), retry in ${retryDelayMs}ms", e)
                delay(retryDelayMs)
                continue
            }
            delay(SessionReloadBackoff.INITIAL_MS)
        }
    }

    Box(Modifier.fillMaxSize().background(MilanBackground)) {
        when (gate) {
            SessionGate.SignedIn -> MilanShell()

            SessionGate.SignedOut -> LoginScreen()

            // 不能留空：会话还没从 DataStore 读出来时窗口是纯黑的，用户看到的就是"黑屏没内容"。
            SessionGate.Loading -> StartupPlaceholder()
        }
    }
}

/**
 * 冷启动的第一帧占位。
 *
 * 只依赖 Compose 自身，不读磁盘、不发网络：它的职责是把"窗口已经出现但内容还没就绪"的那几百毫秒
 * 从纯黑变成"有个东西正在加载"，同时也说明这一步在读本地会话而不是在请求车辆。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StartupPlaceholder() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "MILAN",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 6.sp,
            color = MilanSecondary,
        )
        Spacer(Modifier.height(22.dp))
        LoadingIndicator(color = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            text = "正在载入车辆…",
            style = MaterialTheme.typography.bodySmall,
            color = MilanTertiary,
        )
    }
}
