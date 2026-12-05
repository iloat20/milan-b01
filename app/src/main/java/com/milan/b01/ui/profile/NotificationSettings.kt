package com.milan.b01.ui.profile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.milan.b01.data.AppSettings
import com.milan.b01.data.SettingsRepository
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.components.SectionHeader
import com.milan.b01.ui.theme.MilanSpacing
import com.milan.b01.ui.theme.MilanTertiary
import kotlinx.coroutines.launch

/**
 * 通知设置独立成文件：ProfileScreen 已经接近行数门禁，且权限请求/开关状态
 * 与账户、密码、退出登录没有共享状态。
 */
@Composable
internal fun NotificationSettingsSection(
    settings: AppSettings,
    settingsRepository: SettingsRepository,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var notificationsGranted by remember { mutableStateOf(notificationsAllowed(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsGranted = granted && notificationsAllowed(context)
        if (granted) {
            scope.launch { settingsRepository.setAlertsEnabled(true) }
        }
    }

    Spacer(Modifier.height(MilanSpacing.section))
    SectionHeader("通知")
    MilanCard(padding = 4.dp) {
        SettingsRow(
            label = "车辆提醒",
            value = when {
                !notificationsGranted -> "未授权"
                !settings.alertsEnabled -> "已关闭"
                else -> "已开启"
            },
            onClick = {
                // 用户可能刚从系统通知页返回，先把状态重新读一遍再决定是请求权限还是切换开关。
                notificationsGranted = notificationsAllowed(context)
                when {
                    !notificationsGranted -> {
                        val needsRuntimePermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED
                        if (needsRuntimePermission) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openNotificationSettings(context)
                        }
                    }

                    else -> scope.launch {
                        settingsRepository.setAlertsEnabled(!settings.alertsEnabled)
                    }
                }
            },
        )
        if (notificationsGranted && settings.alertsEnabled) {
            SettingsRow(
                label = "充电提醒",
                value = if (settings.chargeAlertsEnabled) "已开启" else "已关闭",
                onClick = {
                    scope.launch {
                        settingsRepository.setChargeAlertsEnabled(!settings.chargeAlertsEnabled)
                    }
                },
            )
            SettingsRow(
                label = "安全提醒",
                value = if (settings.securityAlertsEnabled) "已开启" else "已关闭",
                onClick = {
                    scope.launch {
                        settingsRepository.setSecurityAlertsEnabled(!settings.securityAlertsEnabled)
                    }
                },
            )
            SettingsRow(
                label = "低电量提醒",
                value = if (settings.lowSocAlertsEnabled) "已开启" else "已关闭",
                onClick = {
                    scope.launch {
                        settingsRepository.setLowSocAlertsEnabled(!settings.lowSocAlertsEnabled)
                    }
                },
            )
            if (settings.lowSocAlertsEnabled) {
                SettingsRow(
                    label = "低电量阈值",
                    value = "${settings.lowSocThreshold}%",
                    onClick = {
                        scope.launch {
                            settingsRepository.setLowSocThreshold(
                                nextAlertThreshold(settings.lowSocThreshold),
                            )
                        }
                    },
                )
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(
                "通知由手机本地根据车况刷新结果评估，不经过第三方服务器；系统深度睡眠时可能延后。",
                style = MaterialTheme.typography.labelSmall,
                color = MilanTertiary,
            )
        }
    }
}

private fun nextAlertThreshold(current: Int): Int {
    val options = AppSettings.LOW_SOC_OPTIONS
    val index = options.indexOf(current)
    return options[(index + 1) % options.size]
}

/** 通知权限 + 系统通知总开关都打开，才认为用户可以收到产品提醒。 */
private fun notificationsAllowed(context: Context): Boolean {
    val runtimeGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
}

/** 权限已给但系统通知被关时，直接带用户去本应用的系统通知页。 */
private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        // 某些 ROM 没有这个系统设置页；留在当前页，用户仍可从系统设置手动打开。
    }
}
