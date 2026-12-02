package com.milan.b01.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.R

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

/**
 * 语义色：业务页只引用这些角色，不再直接写 `Color(0x...)`。
 *
 * 容器色用于提示条/错误卡，文字色用于同色系正文；新增页面时先找现成角色，
 * 找不到再在主题层补，不把一次性色值散到页面里。
 */
val MilanDangerContainer = Color(0xFF2A1416)
val MilanDangerText = Color(0xFFFFB4B0)
val MilanDangerTextSoft = Color(0xFFE0A7AC)
val MilanSuccessContainer = Color(0xFF13241A)
val MilanSuccessText = Color(0xFF9BE7B4)
val MilanWarningContainer = Color(0xFF231E10)
val MilanWarningText = Color(0xFFEFD9A5)
val MilanWarningAccent = Color(0xFFE8C56A)
val MilanMuted = Color(0xFF9AA0A8)
val MilanFaint = Color(0xFF6C727C)
val MilanTextSoft = Color(0xFFD5D8DE)
val MilanSurfaceSubtle = Color(0xFF1F2329)
val MilanDataSurface = Color(0xFF121417)
val MilanMapSurface = Color(0xFF0E0E10)
val MilanChartBar = Color(0xFF2C2C30)
val MilanChartSlice1 = Color(0xFFB9B9BE)
val MilanChartSlice2 = Color(0xFF7C7C82)
val MilanChartSlice3 = Color(0xFF4C4C52)

/** 语义字号：页面只能从这些角色取，不在 `fontSize =` 里写裸 `sp`。 */
object MilanTextSize {
    val Hero = 54.sp
    val Display = 40.sp
    val MetricLarge = 34.sp
    val Title = 30.sp
    val Value = 28.sp
    val Action = 14.sp
    val Chart = 10.sp
}

/**
 * 圆角：卡片 6dp、控件 12dp、胶囊全圆。
 *
 * 参考特斯拉 App 的硬朗面板：卡片只保留很轻的圆角，宽度接近贴边；
 * 不再用 16dp 的大圆角，避免首页看起来像一组浮起的胶囊。
 */
object MilanRadius {
    val card = 6.dp
    val tile = 12.dp
    val chip = 100.dp
    val field = 14.dp
    val sheet = 24.dp
}

/** 页面统一水平留白：手机 8dp 贴边，宽屏仍保留 28dp 呼吸位。 */
object MilanSpacing {
    val screen = 8.dp
    val card = 20.dp
    val gap = 12.dp
    val section = 26.dp
}

/**
 * 全应用字体：Google Sans Flex（SIL OFL 1.1，2025 年开放）。
 *
 * 这套字体只有拉丁/希腊/西里尔字形，不含汉字；中文交给 Android 的系统字体回退，
 * 由设备按系统语言选用自带的系统中文字体（MiSans、OPPO Sans、Noto Sans CJK 等），
 * 因此英文、数字与标点走 Google Sans Flex，汉字始终是设备系统字体。
 *
 * 仓库里的 5 个 ttf 已由 `tools/subset_fonts.py` 裁到应用实际出现的字符（保留 `tnum`）；
 * 改完 UI 文案后重跑该脚本再构建，避免新字符落到系统回退字体。
 */
internal val MilanFontFamily = FontFamily(
    Font(R.font.google_sans_flex_light, FontWeight.Light),
    Font(R.font.google_sans_flex_regular, FontWeight.Normal),
    Font(R.font.google_sans_flex_medium, FontWeight.Medium),
    Font(R.font.google_sans_flex_semi_bold, FontWeight.SemiBold),
    Font(R.font.google_sans_flex_bold, FontWeight.Bold),
)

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
).withFontFamily(MilanFontFamily)

/**
 * 把字体铺到 Typography 的全部 15 个角色。
 *
 * 只改当前显式定义的 11 个会漏掉 M3 组件自己取的 displaySmall / titleLarge 等角色，
 * 那些文字会退回系统字体，看起来一半新一半旧。
 */
private fun Typography.withFontFamily(fontFamily: FontFamily): Typography = Typography(
    displayLarge = displayLarge.copy(fontFamily = fontFamily),
    displayMedium = displayMedium.copy(fontFamily = fontFamily),
    displaySmall = displaySmall.copy(fontFamily = fontFamily),
    headlineLarge = headlineLarge.copy(fontFamily = fontFamily),
    headlineMedium = headlineMedium.copy(fontFamily = fontFamily),
    headlineSmall = headlineSmall.copy(fontFamily = fontFamily),
    titleLarge = titleLarge.copy(fontFamily = fontFamily),
    titleMedium = titleMedium.copy(fontFamily = fontFamily),
    titleSmall = titleSmall.copy(fontFamily = fontFamily),
    bodyLarge = bodyLarge.copy(fontFamily = fontFamily),
    bodyMedium = bodyMedium.copy(fontFamily = fontFamily),
    bodySmall = bodySmall.copy(fontFamily = fontFamily),
    labelLarge = labelLarge.copy(fontFamily = fontFamily),
    labelMedium = labelMedium.copy(fontFamily = fontFamily),
    labelSmall = labelSmall.copy(fontFamily = fontFamily),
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
