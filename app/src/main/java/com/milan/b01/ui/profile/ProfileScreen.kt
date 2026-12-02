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
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.components.OpPasswordDialog
import com.milan.b01.ui.components.SectionHeader
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSpacing
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale
import com.milan.b01.ui.theme.MilanText

private val ProfileDialogProperties = DialogProperties(
    backgroundBlurRadius = 24.dp,
    windowShape = RoundedCornerShape(MilanRadius.sheet),
)

/** 我的：账户 / 控车 / 车辆参数 / 刷新与后台 / 数据 / 关于。 */
@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
    val wide = rememberWideLayout()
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
            color = MilanText,
        )
        Spacer(Modifier.height(18.dp))
        ProfileContent()
    }
}

/**
 * 我的页的全部卡片与弹窗，不含标题和整页滚动。
 *
 * 首页「我的」折叠卡直接复用这一份：设置项、操作密码和退出登录只有一个出口，
 * 不会出现“首页改了、我的页没改”的两套状态。
 */
@Composable
internal fun ProfileContent(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val useCases = remember(context) { AppUseCases.of(context) }
    val session = useCases.session
    val settingsRepository = remember(context) { SettingsRepository(context) }
    val opPasswordStore = useCases.opPassword
    val scope = rememberCoroutineScope()
    val stored by session.session.collectAsStateWithLifecycle(initialValue = null)
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    var editingOpPassword by remember { mutableStateOf(false) }
    var hasOpPassword by remember { mutableStateOf(false) }
    var opPasswordError by remember { mutableStateOf<String?>(null) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(opPasswordStore) {
        hasOpPassword = opPasswordStore.get()?.isNotBlank() == true
    }

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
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
            error = opPasswordError,
            onDismiss = {
                editingOpPassword = false
                opPasswordError = null
            },
            onConfirm = { value ->
                scope.launch {
                    try {
                        opPasswordStore.save(value)
                        hasOpPassword = opPasswordStore.get()?.isNotBlank() == true
                        opPasswordError = null
                        editingOpPassword = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // 保存失败必须留在弹窗里给出可行动文案；此前 ignoreFailure
                        // 会静默吞掉 Keystore/DataStore 写入失败，用户以为密码已生效。
                        opPasswordError = "操作密码保存失败，请重试。"
                    }
                }
            },
            onClear = {
                scope.launch {
                    try {
                        opPasswordStore.clear()
                        hasOpPassword = false
                        opPasswordError = null
                        editingOpPassword = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        opPasswordError = "操作密码清除失败，请重试。"
                    }
                }
            },
        )
    }

    if (showLogoutConfirm) {
        LogoutConfirmDialog(
            useCases = useCases,
            onDismiss = { showLogoutConfirm = false },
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
                    "登录手机号、车辆标识、车况快照、行程与控车记录保存在本机；登录凭据使用 Android Keystore 加密。" +
                        "为完成登录、车况读取、控车与地图展示，App 会向零跑官方接口、高德地图、极验和数美设备指纹服务发送必要数据。" +
                        "接口由零跑官方 App 提供，账号风险自负。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MilanSecondary,
                )
            },
        )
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
