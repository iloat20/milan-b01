package com.milan.b01.ui.profile

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.LogoutUseCase
import com.milan.b01.ui.theme.MilanError
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.util.AppScopes
import kotlinx.coroutines.launch

private val LogoutDialogProperties = DialogProperties(
    backgroundBlurRadius = 24.dp,
    windowShape = RoundedCornerShape(MilanRadius.sheet),
)

/**
 * 退出登录确认。登录会话清不掉时必须留在弹窗里报错；
 * 会话已经失效、但本机清理不完整时关闭弹窗并用 Toast 告知，不能把用户留在假登录态。
 */
@Composable
internal fun LogoutConfirmDialog(
    useCases: AppUseCases,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var loggingOut by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!loggingOut) onDismiss() },
        properties = LogoutDialogProperties,
        shape = RoundedCornerShape(MilanRadius.sheet),
        containerColor = MilanSurface,
        title = { Text("退出登录", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    LogoutUseCase.SCOPE_DESCRIPTION,
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanSecondary,
                )
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MilanError,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    loggingOut = true
                    error = null
                    // 页面切走后不能取消登出清理：用进程级作用域，UseCase 内部再切 IO。
                    AppScopes.main.launch {
                        val result = try {
                            useCases.logout.execute()
                        } catch (e: Exception) {
                            LogoutUseCase.LogoutResult(
                                signedOut = false,
                                message = "退出登录失败：${e.message ?: "未知错误"}",
                            )
                        }
                        loggingOut = false
                        if (result.signedOut) {
                            result.message?.let {
                                Toast.makeText(context, it, Toast.LENGTH_LONG).show()
                            }
                            onDismiss()
                        } else {
                            error = result.message ?: "退出登录失败"
                        }
                    }
                },
                enabled = !loggingOut,
            ) {
                Text(if (loggingOut) "正在退出…" else "退出", color = MilanError)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !loggingOut) {
                Text("取消", color = MilanSecondary)
            }
        },
    )
}
