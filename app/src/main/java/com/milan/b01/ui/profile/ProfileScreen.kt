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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.milan.b01.ui.components.rememberWideLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milan.b01.BuildConfig
import com.milan.b01.data.AppSettings
import com.milan.b01.data.SettingsRepository
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.LogoutUseCase
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.components.MilanDivider
import com.milan.b01.ui.components.OpPasswordDialog
import com.milan.b01.ui.components.SectionHeader
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.util.AppScopes
import com.milan.b01.util.ignoreFailure
import com.milan.b01.ui.theme.MilanError
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSpacing
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import kotlinx.coroutines.launch
import java.util.Locale

private val ProfileDialogProperties = DialogProperties(
    backgroundBlurRadius = 24.dp,
    windowShape = RoundedCornerShape(MilanRadius.sheet),
)

/** 我的：账户 / 控车 / 车辆参数 / 刷新与后台 / 数据 / 关于。 */
@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val useCases = remember(context) { AppUseCases.of(context) }
    val session = useCases.session
    val settingsRepository = remember(context) { SettingsRepository(context) }
    val opPasswordStore = useCases.opPassword
    val scope = rememberCoroutineScope()
    val stored by session.session.collectAsStateWithLifecycle(initialValue = null)
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val wide = rememberWideLayout()

    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    var editingOpPassword by remember { mutableStateOf(false) }
    var hasOpPassword by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var loggingOut by remember { mutableStateOf(false) }

    LaunchedEffect(opPasswordStore) {
        hasOpPassword = opPasswordStore.get()?.isNotBlank() == true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = if (wide) 28.dp else MilanSpacing.screen)
            .padding(top = 10.dp, bottom = 28.dp),
    ) {
        Text(
            "我的",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
        )
        Spacer(Modifier.height(18.dp))

        AccountCard(
            nickname = stored?.selectedNickname?.ifBlank { null } ?: "零跑 B01",
            phone = stored?.phone,
            vin = stored?.selectedVin,
            carType = stored?.selectedCarType,
        )

        Spacer(Modifier.height(MilanSpacing.section))
        SectionHeader("控车")
        MilanCard(padding = 4.dp) {
            SettingsRow(
                icon = MilanIconKind.Lock,
                label = "操作密码",
                value = if (hasOpPassword) "已设置" else "未设置",
                onClick = { editingOpPassword = true },
            )
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Text(
                    "控车指令的 oppwd 由它生成，加密后只保存在本机；" +
                        "卸载重装（或换机）会连带擦掉解密密钥，需要重新输入一次。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
        }

        Spacer(Modifier.height(MilanSpacing.section))
        SectionHeader("车辆参数")
        MilanCard(padding = 4.dp) {
            SettingsRow(
                label = "电池容量",
                value = String.format(Locale.US, "%.1f kWh", settings.batteryKwh),
                onClick = { editing = EditTarget.Battery },
            )
            MilanDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                label = "电价",
                value = String.format(Locale.US, "%.2f 元/kWh", settings.electricityPrice),
                onClick = { editing = EditTarget.Price },
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    "当前数据页不再用容量/电价推算电量或电费；这两项只作为车辆参数保存，" +
                        "不参与任何展示统计。实际账单以充电桩为准。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
        }

        Spacer(Modifier.height(MilanSpacing.section))
        SectionHeader("刷新与后台")
        MilanCard(padding = 4.dp) {
            SettingsRow(
                label = "首页刷新",
                value = "${settings.pollSeconds} 秒",
                onClick = {
                    scope.launch {
                        settingsRepository.setPollSeconds(
                            nextOption(AppSettings.POLL_OPTIONS, settings.pollSeconds),
                        )
                    }
                },
            )
            MilanDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                label = "后台刷新",
                value = if (settings.backgroundEnabled) "已开启" else "已关闭",
                onClick = {
                    scope.launch {
                        settingsRepository.setBackgroundEnabled(!settings.backgroundEnabled)
                        useCases.backgroundTasks.applyStatusSchedule()
                    }
                },
            )
            if (settings.backgroundEnabled) {
                MilanDivider(Modifier.padding(horizontal = 16.dp))
                SettingsRow(
                    label = "后台间隔",
                    value = "${settings.backgroundMinutes} 分钟",
                    onClick = {
                        scope.launch {
                            settingsRepository.setBackgroundMinutes(
                                nextOption(AppSettings.BACKGROUND_OPTIONS, settings.backgroundMinutes),
                            )
                            useCases.backgroundTasks.applyStatusSchedule()
                        }
                    },
                )
            }
            MilanDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                label = "数据保留",
                value = "${settings.retentionDays} 天",
                onClick = {
                    scope.launch {
                        settingsRepository.setRetentionDays(
                            nextOption(AppSettings.RETENTION_OPTIONS, settings.retentionDays),
                        )
                    }
                },
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    "后台刷新由系统调度，深度睡眠时可能延后。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
        }

        Spacer(Modifier.height(MilanSpacing.section))
        SectionHeader("数据")
        MilanCard(padding = 4.dp) {
            SettingsRow(
                icon = MilanIconKind.Refresh,
                label = "立即同步",
                value = "刷新车况",
                onClick = { useCases.backgroundTasks.refreshStatusNow() },
            )
            MilanDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                label = "清空本地缓存",
                value = "车况快照与历史",
                onClick = {
                    scope.launch {
                        useCases.clearCache.execute()
                    }
                },
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    "历史与设置仅保存在本机，不上传任何服务器。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
        }

        Spacer(Modifier.height(MilanSpacing.section))
        SectionHeader("关于")
        MilanCard(padding = 4.dp) {
            SettingsRow(label = "版本", value = "v${BuildConfig.VERSION_NAME}")
            MilanDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow(label = "隐私说明", value = "查看", onClick = { showAbout = true })
        }

        Spacer(Modifier.height(20.dp))
        DangerButton(
            text = "退出登录",
            onClick = { showLogoutConfirm = true },
        )
    }

    editing?.let { target ->
        NumberDialog(
            title = target.title,
            suffix = target.suffix,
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

    if (editingOpPassword) {
        OpPasswordDialog(
            title = if (hasOpPassword) "修改操作密码" else "设置操作密码",
            hint = if (hasOpPassword) {
                "重新输入可覆盖，清除后控车需要再输入一次。"
            } else {
                "控车（解锁、空调等）都需要它，密码会加密后保存在本机。"
            },
            hasPassword = hasOpPassword,
            onDismiss = { editingOpPassword = false },
            onConfirm = { value ->
                scope.launch {
                    ignoreFailure { opPasswordStore.save(value) }
                    hasOpPassword = opPasswordStore.get()?.isNotBlank() == true
                }
                editingOpPassword = false
            },
            onClear = {
                scope.launch {
                    opPasswordStore.clear()
                    hasOpPassword = false
                }
                editingOpPassword = false
            },
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { if (!loggingOut) showLogoutConfirm = false },
            properties = ProfileDialogProperties,
            shape = RoundedCornerShape(MilanRadius.sheet),
            containerColor = MilanSurface,
            title = { Text("退出登录", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    LogoutUseCase.SCOPE_DESCRIPTION,
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        loggingOut = true
                        // 登出清理不能被页面切换取消：它要做停 Worker、清密码/历史/会话。
                        // 用进程级作用域；LogoutUseCase 内部继续用 IO 做重活。
                        AppScopes.main.launch {
                            try {
                                useCases.logout.execute()
                            } finally {
                                // 清理中途任何一步失败，都不能把弹窗和按钮永远卡在“正在退出”。
                                loggingOut = false
                                showLogoutConfirm = false
                            }
                        }
                    },
                    enabled = !loggingOut,
                ) {
                    Text(if (loggingOut) "正在退出…" else "退出", color = MilanError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }, enabled = !loggingOut) {
                    Text("取消", color = MilanSecondary)
                }
            },
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            properties = ProfileDialogProperties,
            shape = RoundedCornerShape(MilanRadius.sheet),
            containerColor = MilanSurface,
            confirmButton = {
                TextButton(onClick = { showAbout = false }) {
                    Text("知道了", color = MilanPrimary)
                }
            },
            title = { Text("数据与隐私", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "MILAN 是个人自用客户端，仅为自己的车辆读取车况、下发官方指令。" +
                        "登录凭据、车况快照与统计数据只写入本机存储，不会上传到任何第三方服务。" +
                        "接口由零跑官方 App 提供，账号风险自负。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanSecondary,
                )
            },
        )
    }
}

/** 账户卡：车名 + 手机号 + VIN，右侧一辆车的线稿，作为"我的车"的视觉锚点。 */
@Composable
private fun AccountCard(nickname: String, phone: String?, vin: String?, carType: String?) {
    MilanCard(padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(nickname, style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(4.dp))
                Text(
                    listOfNotNull(
                        maskPhone(phone),
                        vin?.takeLast(6)?.let { "VIN …$it" },
                        carType?.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
            IconBadge {
                MilanIcon(MilanIconKind.Car, size = 30.dp, tint = MilanSecondary, strokeWidth = 1.5.dp)
            }
        }
    }
}

@Composable
private fun IconBadge(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MilanSurfaceHigh),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) { content() }
}

@Composable
private fun DangerButton(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(MilanSurface)
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(text, color = MilanError, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 设置行：左标题右值，可点则带右箭头。 */
@Composable
private fun SettingsRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    icon: MilanIconKind? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            MilanIcon(icon, size = 17.dp, tint = MilanSecondary, strokeWidth = 1.6.dp)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            label,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = if (onClick != null) MilanPrimary else MilanTertiary,
        )
        if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            MilanIcon(MilanIconKind.Chevron, size = 13.dp, tint = MilanTertiary, strokeWidth = 1.8.dp)
        }
    }
}

private enum class EditTarget(val title: String, val suffix: String) {
    Battery("电池容量", "kWh"),
    Price("电价", "元/kWh"),
}

/** 在一组候选值里循环取下一个，用于"点一下切换一档"的设置行。 */
private fun nextOption(options: List<Int>, current: Int): Int {
    if (options.isEmpty()) return current
    val index = options.indexOf(current)
    return options[(index + 1) % options.size]
}

private fun maskPhone(phone: String?): String? {
    if (phone.isNullOrBlank() || phone.length < 7) return null
    return phone.take(3) + "****" + phone.takeLast(4)
}
