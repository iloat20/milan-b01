package com.milan.b01.ui.profile

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanTertiary
import java.util.Locale

private val NumberDialogProperties = DialogProperties(
    backgroundBlurRadius = 24.dp,
    windowShape = RoundedCornerShape(MilanRadius.sheet),
)

/** 车辆参数编辑弹窗：电池容量 / 电价共用，只接受正数。 */
@Composable
internal fun NumberDialog(
    title: String,
    suffix: String,
    current: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    val state = rememberTextFieldState(initialText = String.format(Locale.US, "%.2f", current))
    val text = state.text.toString()
    val parsed = text.trim().toDoubleOrNull()
    val valid = parsed != null && parsed > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = NumberDialogProperties,
        shape = RoundedCornerShape(MilanRadius.sheet),
        containerColor = MilanSurface,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
                label = { Text(suffix) },
                shape = RoundedCornerShape(MilanRadius.field),
                isError = text.isNotEmpty() && !valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MilanPrimary,
                    unfocusedBorderColor = MilanBorder,
                    focusedLabelColor = MilanPrimary,
                    unfocusedLabelColor = MilanTertiary,
                    cursorColor = MilanPrimary,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onConfirm) }, enabled = valid) {
                Text("保存", color = if (valid) MilanPrimary else MilanTertiary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = MilanSecondary) }
        },
    )
}
