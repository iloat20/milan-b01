package com.milan.b01.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanSurfacePressed
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText

/**
 * 特斯拉式圆形控制键：48dp 圆底 + 图标，动作名放圆下方。
 *
 * 卡片里的空调/车身动作共用这一颗键：图标先被看见，文字只做解释；
 * 激活态用更深圆底，按下即执行，不再用一排同样重的文字方块。
 *
 * 0.4.59 起整组（圆 + 文字）一起缩放并带触觉：以前按下只有瞬间的 ripple，
 * 手指离开后看不出"这一下已经被接住"。
 *
 * [progress] 为非空时画确定性进度环（4 段阶段：排队/执行/待确认/完成）；
 * 为 null 时退回不定态转圈。进度只做展示，阶段由共享反馈层推导。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MilanCircleAction(
    label: String,
    icon: MilanIconKind,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    enabled: Boolean = true,
    active: Boolean = false,
    progress: Float? = null,
    onClick: () -> Unit,
) {
    val pressSource = rememberPressSource()
    val haptic = rememberControlHaptic()
    val pressed by pressSource.collectIsPressedAsState()
    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .milanPressScale(pressSource, enabled = enabled && !busy)
            .clickable(
                enabled = enabled && !busy,
                interactionSource = pressSource,
                indication = null,
                onClick = {
                    // 触感只是辅助反馈：个别 ROM/无障碍环境拿不到 HapticFeedback 时
                    // 不能让一次点击因为抛异常而中断下发。
                    try {
                        haptic()
                    } catch (_: Exception) {
                        // 触感失败不影响下发。
                    }
                    onClick()
                },
            )
            .semantics {
                role = Role.Button
                contentDescription = if (busy) "$label，执行中" else label
                if (!enabled || busy) disabled()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (active || pressed) MilanSurfacePressed else MilanSurfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            when {
                busy && progress != null -> CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = MilanText,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )

                busy -> LoadingIndicator(color = MilanText, modifier = Modifier.size(20.dp))

                else -> MilanCardIcon(
                    icon,
                    size = 20.dp,
                    tint = if (enabled) MilanText else MilanTertiary,
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MilanSecondary else MilanTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
