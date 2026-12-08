package com.milan.b01.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanMotion
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanWarning
import kotlinx.coroutines.delay

/**
 * 特斯拉式无卡片折叠行：整行透明，只靠图标、标题、副标题和留白分组，不画分割线。
 * 展开后的具体卡片直接落在纯黑背景上，不再套第二层玻璃容器。
 *
 * 展开/收起有真实的高度过渡：以前是 `if (expanded)` 硬切，内容一帧内整块出现或消失，
 * 用户点完看不出"是我把它打开的"。chevron 同步跟着转，不再瞬间翻面。
 */
@Composable
internal fun HomeSectionRow(
    icon: MilanIconKind,
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    warning: Boolean = false,
    content: @Composable () -> Unit,
) {
    // 只把 State 交给绘制阶段：chevron 每帧只重绘，不再重组整行。
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MilanMotion.expand,
        label = "chevron",
    )
    val activeAlpha by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(MilanMotion.EXPAND_FADE_MS),
        label = "active",
    )
    // 展开后把这一行的内容带回可视区：列表页点开第五条时，内容往往从屏幕底部开始，
    // 用户还得再滑一次才能看见自己刚打开的东西。
    val contentRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(expanded) {
        if (expanded) {
            // 等高度展开动画走完再滚，避免按动画中途的矮高度计算目标位置。
            delay(MilanMotion.EXPAND_FADE_MS.toLong())
            contentRequester.bringIntoView()
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .semantics {
                    role = Role.Button
                    contentDescription = "$title，$subtitle，${if (expanded) "收起" else "展开"}"
                }
                .heightIn(min = 56.dp)
                .padding(vertical = 7.dp)
                // 展开行左侧的 2dp 指示条：页面同时只会展开一条，用户需要知道"当前在哪"。
                .drawBehind {
                    if (activeAlpha <= 0.01f) return@drawBehind
                    val width = 2.dp.toPx()
                    val height = 22.dp.toPx()
                    drawRoundRect(
                        color = MilanText.copy(alpha = 0.9f * activeAlpha),
                        topLeft = Offset(0f, (size.height - height) / 2f),
                        size = Size(width, height),
                        cornerRadius = CornerRadius(width / 2f, width / 2f),
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MilanCardIcon(
                icon,
                size = 19.dp,
                tint = if (warning) MilanWarning else MilanSecondary,
            )
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MilanText,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (warning) MilanWarning else MilanTertiary,
                    maxLines = 1,
                )
            }
            MilanIcon(
                MilanIconKind.Chevron,
                modifier = Modifier.rotate(chevronRotation),
                size = 14.dp,
                tint = if (expanded) MilanSecondary else MilanTertiary,
                strokeWidth = 1.5.dp,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MilanMotion.expandSize) +
                fadeIn(animationSpec = tween(MilanMotion.EXPAND_FADE_MS)),
            exit = shrinkVertically(animationSpec = MilanMotion.expandSize) +
                fadeOut(animationSpec = tween(MilanMotion.EXPAND_FADE_MS)),
        ) {
            Column(
                modifier = Modifier.bringIntoViewRequester(contentRequester),
            ) {
                Spacer(Modifier.height(8.dp))
                content()
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
