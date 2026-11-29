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
import com.milan.b01.data.CarWindow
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
 * 四扇车窗逐个读数：左前 / 右前 / 左后 / 右后。
 *
 * 上面那格"车窗"只回答"有没有任意一扇开着"；这里回答"哪一扇、开多大"，
 * 每个窗位只用自己的状态键与百分比键，缺哪个就写"未上报"，不用邻窗顶替。
 */
@Composable
internal fun HomeWindowRow(windows: List<CarWindow>, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(HomeDensity.row)) {
        windows.forEach { window ->
            val accent = when {
                window.closing -> MilanWarning
                window.percent != null && window.percent > 0.0 -> MilanWarning
                window.closed == true -> MilanWarning
                window.closed == false || window.percent != null -> MilanText
                else -> MilanTertiary
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    window.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                    maxLines = 1,
                )
                Text(
                    window.stateLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = accent,
                    maxLines = 1,
                )
            }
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
