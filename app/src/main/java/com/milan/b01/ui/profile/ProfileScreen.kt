package com.milan.b01.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milan.b01.BuildConfig
import com.milan.b01.data.AppSettings
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.SettingsRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.work.StatusRefreshWorker
import kotlinx.coroutines.launch
import java.util.Locale

/** 我的：账户 / 车辆参数 / 安全 / 数据 / 关于。 */
@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val session = remember(context) { SessionRepository(context) }
    val settingsRepository = remember(context) { SettingsRepository(context) }
    val scope = rememberCoroutineScope()
    val stored by session.session.collectAsStateWithLifecycle(initialValue = null)
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var showAbout by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 24.dp, bottom = 28.dp),
    ) {
        Text("我的", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(18.dp))

        Group(title = "账户") {
            Row("账号", maskPhone(stored?.phone))
            Row("车辆", stored?.selectedNickname?.ifBlank { null } ?: "B01")
            Row("VIN", stored?.selectedVin?.takeLast(6)?.let { "…$it" } ?: "--")
            Row("车型", stored?.selectedCarType?.ifBlank { null } ?: "--")
        }

        Spacer(Modifier.height(14.dp))
        Group(title = "车辆参数") {
            Row(
                "电池容量",
                String.format(Locale.US, "%.1f kWh", settings.batteryKwh),
                onClick = { editing = EditTarget.Battery },
            )
            Row(
                "电价",
                String.format(Locale.US, "%.2f 元/kWh", settings.electricityPrice),
                onClick = { editing = EditTarget.Price },
            )
            Hint("用于费用估算；实际账单以充电桩为准。")
        }

        Spacer(Modifier.height(14.dp))
        Group(title = "安全") {
            SwitchRow(
                label = "生物识别",
                description = "解锁与敏感操作前验证指纹/面容",
                checked = settings.biometricEnabled,
                onCheckedChange = { scope.launch { settingsRepository.setBiometricEnabled(it) } },
            )
            Hint("本机不保存官方账号密码；控车密码仅在需要时临时输入。")
        }

        Spacer(Modifier.height(14.dp))
        Group(title = "数据") {
            Row("立即同步", "刷新车况") {
                StatusRefreshWorker.refreshNow(context)
            }
            Row("清空本地缓存", "车况快照与镜像", onClick = {
                scope.launch {
                    StatusCache(context).clear()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.milan.b01.data.HistoryRepository(context).clear()
                    }
                }
            })
            Hint("历史与设置仅保存在本机，不上传任何服务器。")
        }

        Spacer(Modifier.height(14.dp))
        Group(title = "关于") {
            Row("版本", "v${BuildConfig.VERSION_NAME}")
            Row("隐私说明", "查看", onClick = { showAbout = true })
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF2A1518))
                .clickable { scope.launch { session.clear() } }
                .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Text("退出登录", color = Color(0xFFFF9AA2), style = MaterialTheme.typography.bodyMedium)
        }
    }

    editing?.let { target ->
        EditDialog(
            target = target,
            current = when (target) {
                EditTarget.Battery -> settings.batteryKwh
                EditTarget.Price -> settings.electricityPrice
            },
            onDismiss = { editing = null },
            onConfirm = { value ->
                scope.launch {
                    when (target) {
                        EditTarget.Battery -> settingsRepository.setBatteryKwh(value)
                        EditTarget.Price -> settingsRepository.setElectricityPrice(value)
                    }
                }
                editing = null
            },
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("知道了") } },
            title = { Text("数据与隐私") },
            text = {
                Text(
                    "MILAN 是个人自用客户端，仅为自己的车辆读取车况、下发官方指令。" +
                        "登录凭据、车况快照与统计数据只写入本机存储，不会上传到任何第三方服务。" +
                        "接口由零跑官方 App 提供，账号风险自负。",
                )
            },
            containerColor = MilanSurface,
        )
    }
}

private enum class EditTarget(val title: String, val suffix: String) {
    Battery("电池容量", "kWh"),
    Price("电价", "元/kWh"),
}

@Composable
private fun EditDialog(
    target: EditTarget,
    current: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    var text by remember(target) { mutableStateOf(String.format(Locale.US, "%.2f", current)) }
    val parsed = text.trim().toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(target.title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(target.suffix) },
                isError = parsed == null || parsed <= 0,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = parsed != null && parsed > 0,
            ) { Text("保存", color = if (parsed != null && parsed > 0) MilanPrimary else Color(0xFF6C727C)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        containerColor = MilanSurface,
    )
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF6C727C),
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MilanSurface)
                .padding(vertical = 6.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun Row(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color(0xFF9AA3AF), style = MaterialTheme.typography.bodyMedium)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (onClick != null) MilanPrimary else Color(0xFFF5F7FA),
        )
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(2.dp))
            Text(description, style = MaterialTheme.typography.labelSmall, color = Color(0xFF6C727C))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MilanPrimary,
                uncheckedThumbColor = Color(0xFF9AA3AF),
                uncheckedTrackColor = Color(0xFF262A30),
            ),
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Color(0xFF6C727C),
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
    )
}

private fun maskPhone(phone: String?): String {
    if (phone.isNullOrBlank() || phone.length < 7) return "--"
    return phone.take(3) + "****" + phone.takeLast(4)
}
