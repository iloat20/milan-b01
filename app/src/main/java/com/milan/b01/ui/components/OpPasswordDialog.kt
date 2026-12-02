package com.milan.b01.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanError
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanTertiary

/**
 * 操作密码弹窗。
 *
 * 首页（控车前补录）与「我的」（设置/修改/清除）共用同一份实现：校验规则（4–6 位数字）、
 * 错误态、清除入口只维护一处，避免两处漂移。
 */
@Composable
fun OpPasswordDialog(
    title: String,
    hint: String,
    hasPassword: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
    error: String? = null,
) {
    val state = rememberTextFieldState()
    val text = state.text.toString()
    val valid = text.trim().length in 4..6
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        properties = DialogProperties(
            backgroundBlurRadius = 24.dp,
            windowShape = RoundedCornerShape(MilanRadius.sheet),
        ),
        shape = RoundedCornerShape(MilanRadius.sheet),
        containerColor = MilanSurface,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MilanSecondary)
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MilanError)
                }
                Spacer(Modifier.height(14.dp))
                OutlinedSecureTextField(
                    state = state,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("操作密码") },
                    shape = RoundedCornerShape(MilanRadius.field),
                    inputTransformation = InputTransformation {
                        val digits = asCharSequence().filter(Char::isDigit).take(6).toString()
                        if (digits != asCharSequence().toString()) {
                            replace(0, length, digits)
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    isError = text.isNotEmpty() && !valid,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MilanPrimary,
                        unfocusedBorderColor = MilanBorder,
                        focusedLabelColor = MilanPrimary,
                        unfocusedLabelColor = MilanTertiary,
                        cursorColor = MilanPrimary,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "密码加密后只保存在本机，用于磁贴与小组件后台下发指令，可在「我的 → 控车」清除。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = valid) {
                Text(
                    if (hasPassword) "保存" else "确定",
                    color = if (valid) MilanPrimary else MilanTertiary,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        dismissButton = {
            Row {
                if (hasPassword && onClear != null) {
                    TextButton(onClick = onClear) { Text("清除", color = MilanError) }
                }
                TextButton(onClick = onDismiss) { Text("取消", color = MilanSecondary) }
            }
        },
    )
}
