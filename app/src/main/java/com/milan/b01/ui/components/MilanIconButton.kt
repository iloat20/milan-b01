package com.milan.b01.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText

/** 圆形图标按钮，用于标题栏的刷新等轻动作。 */
@Composable
fun MilanIconButton(
    kind: MilanIconKind,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 38.dp,
) {
    Box(
        // minimumInteractive 在外、size 在内。注意：本 BOM 的最小触控区是**命中扩展**
        // （hit-slop）而非放大布局，所以量出来的尺寸仍是 38dp；两种顺序实测都是 38dp，
        // 这不是"顺序写错"的缺陷，别按 48dp 去断言（MilanIconButtonTest 里记过这一笔）。
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .clip(RoundedCornerShape(50))
            .background(MilanSurface)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        MilanIcon(
            kind,
            size = size * 0.52f,
            tint = if (enabled) MilanText else MilanTertiary,
            strokeWidth = 1.8.dp,
        )
    }
}
