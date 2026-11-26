package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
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
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanWarning
import com.milan.b01.ui.theme.MilanText

/** 首页拆分卡片共用的小标题：图标 + 低对比标题 + 右侧事实，不再重复大标题。 */
@Composable
internal fun HomeCardHead(
    icon: MilanIconKind,
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        MilanCardIcon(icon, size = 14.dp, tint = MilanTertiary)
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = MilanTertiary,
            modifier = Modifier.weight(1f),
        )
        trailing?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
        }
    }
}

/**
 * 开合状态格：状态只用三态，未知不画成"已关闭"。
 *
 * 底色比卡片再亮一档，让 2×2 的车身状态在没有分割线时也能读出分组。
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
        modifier = modifier
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(MilanSurfaceHigh)
            .padding(horizontal = HomeDensity.cellHorizontal, vertical = HomeDensity.cellVertical),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MilanCardIcon(icon, size = 14.dp, tint = accent)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MilanSecondary)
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
