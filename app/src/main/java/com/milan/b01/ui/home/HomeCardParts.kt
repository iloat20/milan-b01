package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanWarning

/** 首页拆分卡片共用的小标题：图标 + 低对比标题 + 右侧事实，不再重复大标题。 */
@Composable
internal fun HomeCardHead(
    icon: MilanIconKind,
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        MilanCardIcon(icon, size = 13.dp, tint = MilanTertiary)
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.5.sp),
            fontWeight = FontWeight.Medium,
            color = MilanSecondary,
            modifier = Modifier.weight(1f),
        )
        trailing?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
        }
    }
}

/**
 * 开合状态：四列读数，不再画 2×2 小方块。
 *
 * 状态只用三态，未知不画成"已关闭"；靠字号和留白分组，避免卡片里再套卡片。
 */
@Composable
internal fun HomeOpenStateCell(
    icon: MilanIconKind,
    label: String,
    open: Boolean?,
    modifier: Modifier = Modifier,
) {
    val accent = when (open) {
        true -> MilanWarning
        false -> MilanText
        null -> MilanTertiary
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MilanCardIcon(icon, size = 13.dp, tint = accent)
            Spacer(Modifier.width(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MilanTertiary,
                maxLines = 1,
            )
        }
        Text(
            when (open) {
                true -> "未关"
                false -> "已关闭"
                null -> "未知"
            },
            style = MaterialTheme.typography.bodySmall,
            color = accent,
        )
    }
}
