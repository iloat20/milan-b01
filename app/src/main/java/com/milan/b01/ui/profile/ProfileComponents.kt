package com.milan.b01.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanError
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText

/**
 * 设置页的纯展示组件。
 *
 * 从 `ProfileScreen.kt` 拆出来的原因：页面本体负责状态与 UseCase 编排，账户卡/设置行
 * 只按参数渲染。混在一个 480 行文件里时，任何设置逻辑改动都要跨过一整段 UI 代码审阅。
 */

/** 账户卡：车名 + 手机号 + VIN，右侧一辆车的线稿，作为"我的车"的视觉锚点。 */
@Composable
internal fun AccountCard(nickname: String, phone: String?, vin: String?, carType: String?) {
    MilanCard(padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(nickname, style = MaterialTheme.typography.titleMedium, color = MilanText)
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
internal fun DangerButton(text: String, onClick: () -> Unit) {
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
internal fun SettingsRow(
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
            color = MilanText,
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

private fun maskPhone(phone: String?): String? {
    if (phone.isNullOrBlank() || phone.length < 7) return null
    return phone.take(3) + "****" + phone.takeLast(4)
}
