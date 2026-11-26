package com.milan.b01.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * MILAN 设计令牌：极简黑白灰。
 *
 * 底色纯黑、卡片近黑，界面里几乎不出现彩色；只有充电、告警、失败三处用功能色。
 * 主色是白色（特斯拉式），强调靠字重、留白和圆角层级而不是高饱和色块。
 */
val MilanBackground = Color(0xFF000000)
val MilanSurface = Color(0xFF141416)
val MilanSurfaceHigh = Color(0xFF1E1E20)
val MilanSurfacePressed = Color(0xFF27272A)
val MilanBorder = Color(0xFF2A2A2C)
val MilanPrimary = Color(0xFFFFFFFF)
val MilanOnPrimary = Color(0xFF000000)
val MilanSuccess = Color(0xFF34C759)
val MilanWarning = Color(0xFFE9B949)
val MilanError = Color(0xFFFF453A)
val MilanText = Color(0xFFFFFFFF)
val MilanSecondary = Color(0xFFC2C2C8)
val MilanTertiary = Color(0xFFA6A6AE)

/** 圆角：卡片 16dp、控件 12dp、胶囊全圆；比上一版的 24/18 更克制，贴近特斯拉 App 的硬朗面板。 */
object MilanRadius {
    val card = 16.dp
    val tile = 12.dp
    val chip = 100.dp
    val field = 14.dp
    val sheet = 24.dp
}

/** 页面统一水平留白。 */
object MilanSpacing {
    val screen = 20.dp
    val card = 20.dp
    val gap = 12.dp
    val section = 26.dp
}

private val MilanTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Light,
        fontSize = 54.sp,
        letterSpacing = (-2).sp,
        fontFeatureSettings = "tnum",
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Light,
        fontSize = 42.sp,
        letterSpacing = (-1.2).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 17.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.4.sp),
)

private val MilanColors = darkColorScheme(
    primary = MilanPrimary,
    onPrimary = MilanOnPrimary,
    background = MilanBackground,
    onBackground = MilanText,
    surface = MilanSurface,
    onSurface = MilanText,
    surfaceVariant = MilanSurfaceHigh,
    onSurfaceVariant = MilanSecondary,
    // Expressive 组件（ButtonGroup 的 ToggleButton 等）按 surfaceContainer 色阶取底色。
    surfaceContainerLowest = MilanBackground,
    surfaceContainerLow = MilanSurface,
    surfaceContainer = MilanSurfaceHigh,
    surfaceContainerHigh = MilanSurfacePressed,
    surfaceContainerHighest = MilanBorder,
    outline = MilanBorder,
    error = MilanError,
    onError = Color.White,
)

@Composable
fun MilanTheme(content: @Composable () -> Unit) {
    // 应用固定纯暗色：不跟随系统浅色模式，也不依赖 Haze 的 uiMode 判定。
    MaterialTheme(
        colorScheme = MilanColors,
        typography = MilanTypography,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
