package com.milan.b01.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.icons.MilanActionIcon
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanDangerContainer
import com.milan.b01.ui.theme.MilanDangerText
import com.milan.b01.ui.theme.MilanError
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSuccessContainer
import com.milan.b01.ui.theme.MilanSuccessText
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanSurfaceBottom
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanSurfacePressed
import com.milan.b01.ui.theme.MilanSurfaceTop
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanTextSize
import com.milan.b01.ui.theme.MilanTopHighlight

/** 基础卡片：纯黑页面上的深灰面板，2% 垂直渐变 + 顶部 1px 高光，不用玻璃/模糊。 */
@Composable
fun MilanCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            // 2% 垂直渐变 + 1px 顶部高光：不靠模糊也能让面板从纯黑里"立"起来。
            .background(
                Brush.verticalGradient(listOf(MilanSurfaceTop, MilanSurfaceBottom)),
            )
            .drawBehind {
                drawLine(
                    color = MilanTopHighlight,
                    start = Offset(0f, 0.5.dp.toPx()),
                    end = Offset(size.width, 0.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(padding),
        content = content,
    )
}

/** 分组小标题：小字号、字距略宽、低对比。 */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = MilanTertiary,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
        }
    }
}

/** 顶部/中部提示条：白色小圆点 + 一句话，失败用功能红。 */
@Composable
fun StatusBanner(
    message: String,
    /** 由调用方按结构化结果传入，不再从文案里猜"失败/错误/密码"。 */
    failed: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** “结果确认中”是真实状态，不能点一下就当已处理；这类提示条不给关闭入口。 */
    dismissible: Boolean = true,
) {
    val accent = if (failed) MilanError else MilanSuccess
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(if (failed) MilanDangerContainer else MilanSuccessContainer)
            .then(if (dismissible) Modifier.clickable { onDismiss() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(accent),
        )
        Spacer(Modifier.size(10.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = if (failed) MilanDangerText else MilanSuccessText,
            modifier = Modifier.weight(1f),
        )
        if (dismissible) {
            MilanIcon(MilanIconKind.Close, size = 14.dp, tint = MilanTertiary, strokeWidth = 1.8.dp)
        }
    }
}

/**
 * 首页快捷控制：无容器单色实心 glyph，特斯拉式一排四项，无动作名。
 *
 * 不画圆底/描边/瓷器高光：glyph 直接落在页面底色上，状态由 Hero 与无障碍文案承担；
 * 不重复动作名/状态副标题，让四个图标与参考图一样只表达形状。
 *
 * 0.4.59 起按下有缩放 + 触觉：图标没有容器，按下时如果完全不动，用户在车辆回报前
 * 得不到任何"点中了"的证据。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickAction(
    kind: MilanIconKind,
    label: String,
    hint: String?,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val pressSource = rememberPressSource()
    val haptic = rememberControlHaptic()
    Box(
        modifier = modifier.height(64.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .alpha(if (enabled) 1f else 0.62f)
                .milanPressScale(pressSource, enabled = enabled && !busy)
                .clickable(
                    enabled = enabled && !busy,
                    interactionSource = pressSource,
                    indication = null,
                    onClick = {
                        haptic()
                        onClick()
                    },
                )
                .semantics {
                    role = Role.Button
                    contentDescription = if (hint != null) "$label，$hint" else label
                    if (!enabled || busy) disabled()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                LoadingIndicator(
                    color = MilanText,
                    modifier = Modifier.size(24.dp),
                )
            } else {
                MilanActionIcon(
                    kind = kind,
                    size = 24.dp,
                    tint = MilanSecondary,
                )
            }
        }
    }
}

/** 分组内的控制瓦片：文字为主，按下即执行。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ControlTile(
    label: String,
    modifier: Modifier = Modifier,
    icon: MilanIconKind? = null,
    busy: Boolean = false,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    trailing: String? = null,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val pressSource = rememberPressSource()
    val haptic = rememberControlHaptic()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(if (emphasized) MilanSurfacePressed else MilanSurfaceHigh)
            .border(1.dp, MilanBorder, RoundedCornerShape(MilanRadius.tile))
            .heightIn(min = 48.dp)
            .milanPressScale(pressSource, enabled = enabled && !busy)
            .clickable(
                enabled = enabled && !busy,
                interactionSource = pressSource,
                indication = null,
                onClick = {
                    haptic()
                    onClick()
                },
            )
            .semantics {
                role = Role.Button
                contentDescription = if (busy) "$label，执行中" else label
                if (!enabled || busy) disabled()
            }
            .padding(
                horizontal = if (compact) 6.dp else 12.dp,
                vertical = 14.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            LoadingIndicator(color = MilanText, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(8.dp))
        } else if (icon != null) {
            MilanCardIcon(
                icon,
                size = 16.dp,
                tint = when {
                    // 禁用只降图标：文字保持可读，否则 11sp 灰色再乘 0.4 会低于 4.5:1。
                    !enabled -> MilanSecondary.copy(alpha = 0.4f)

                    emphasized -> MilanText

                    else -> MilanSecondary
                },
            )
            Spacer(Modifier.size(8.dp))
        }
        Text(
            if (busy) "执行中" else label,
            style = if (compact) {
                MaterialTheme.typography.labelMedium
            } else {
                MaterialTheme.typography.bodyLarge
            },
            fontWeight = FontWeight.Medium,
            // 禁用态用第三级文字色表达不可点，不再整行乘透明度。
            color = if (enabled) MilanText else MilanTertiary,
            // 紧凑瓦片只放一行：四枚空调动作并排时，宁可缩字号也不折行。
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            // 纯文字按钮（空调四钮）居中；带图标的行保持左对齐，避免文字跑到图标右边中间。
            textAlign = if (icon == null) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Text(trailing, style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
        }
    }
}

/** 数值 + 标签的纵向组合，用于卡片底部的三四个指标。 */
@Composable
fun Metric(label: String, value: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    Column(modifier = modifier) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = MilanText,
            textAlign = align,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MilanTertiary, textAlign = align)
    }
}

/** 未就绪的占位条。 */
@Composable
fun SkeletonLine(height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(MilanSurface),
    )
}

/** 空状态/错误状态卡片。 */
@Composable
fun MilanNoticeCard(
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    emphasized: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(if (emphasized) MilanDangerContainer else MilanSurface)
            .padding(20.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Top,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = if (emphasized) MilanDangerText else MilanText,
        )
        Spacer(Modifier.height(6.dp))
        Text(description, style = MaterialTheme.typography.bodySmall, color = MilanSecondary)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = MilanTextSize.Action),
                color = MilanText,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MilanSurfaceHigh)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

/**
 * 下拉刷新指示器：只在顶部留一枚细转圈，不铺 Material 默认的圆形底板，
 * 否则它会浮在标题栏上方像多了一个按钮。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.MilanPullIndicator(isRefreshing: Boolean) {
    if (!isRefreshing) return
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .padding(top = 6.dp),
    ) {
        LoadingIndicator(
            modifier = Modifier.size(22.dp),
            color = MilanText,
        )
    }
}

/**
 * 是否使用宽屏排版。
 *
 * 用 `LocalWindowInfo.containerSize` 而不是 `Configuration.screenWidthDp`：
 * 分屏、自由窗口、折叠屏展开时窗口宽度会变，屏幕宽度不会，后者会导致排版切不过来。
 */
@Composable
fun rememberWideLayout(thresholdDp: Int = 600): Boolean {
    val density = LocalDensity.current
    val widthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    return widthDp >= thresholdDp.dp
}

/** 手机号脱敏：保留前 3 后 4，中间四位固定星号；长度不足 7 位时视为缺失。 */
internal fun maskPhone(phone: String?): String? {
    if (phone.isNullOrBlank() || phone.length < 7) return null
    return phone.take(3) + "****" + phone.takeLast(4)
}
