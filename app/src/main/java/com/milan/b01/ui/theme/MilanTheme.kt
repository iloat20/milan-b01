package com.milan.b01.ui.theme

import androidx.compose.animation.core.spring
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
import androidx.compose.ui.unit.IntSize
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

/**
 * 卡片材质：顶端略亮、底端略暗的 2% 垂直渐变。
 *
 * 纯平 `#141416` 在 OLED 低亮度下几乎和纯黑分不出边界，卡片会"糊"在背景里；
 * 渐变只差 6 个色阶，不引入玻璃/模糊，却能给面板一个受光的实体感。
 * 配合 [MilanTopHighlight] 的 1px 顶部高光，边缘就立住了。
 */
val MilanSurfaceTop = Color(0xFF17181A)
val MilanSurfaceBottom = Color(0xFF121214)
val MilanTopHighlight = Color(0x0AFFFFFF)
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
val MilanTextSoft = Color(0xFFD5D8DE)
val MilanSurfaceSubtle = Color(0xFF1F2329)
val MilanDataSurface = Color(0xFF121417)
val MilanMapSurface = Color(0xFF0E0E10)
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

    /**
     * 卡片里的**次级数值**（同一张卡里比主数字低一档、但仍要能一眼读出的数）。
     *
     * 定 22sp 是为了和 28~30sp 的主数字拉开一档、又不掉进 13sp caption 的读数区：
     * 13sp 跟在 30sp 的数字后面，人眼会当成说明文字而不是数值。
     */
    val MetricSmall = 22.sp
    val Action = 14.sp
    val Chart = 10.sp
}

/**
 * 圆角：卡片 8dp、控件/输入框 12dp、底部面板 24dp、胶囊全圆。
 *
 * 参考特斯拉 App 的硬朗面板：圆角只比"直角"软一档，宽度接近贴边。
 * 此前 card 6 / tile 12 / field 14 / sheet 24 四档混用，同一个页面里
 * 相邻控件的圆角差 2dp，肉眼说不出哪里不对但会觉得"不齐"；现在收敛成
 * 8 / 12 / 24 三档，field 并入 tile。
 *
 * `chip` 目前没有页面引用（0.4.59 核查），但它是"胶囊全圆"这一档的规格位：
 * 删掉后下次要胶囊圆角又得重新决定数值并散落到页面里，所以保留为规格而不是死代码。
 */
object MilanRadius {
    val card = 8.dp
    val tile = 12.dp
    val chip = 100.dp
    val field = 12.dp
    val sheet = 24.dp
}

/**
 * 页面统一水平留白：手机 8dp 贴边，宽屏仍保留 28dp 呼吸位。
 *
 * `card` / `gap` 目前没有页面引用（0.4.59 核查）：页面实际用的是 `HomeDensity` 那套
 * 更紧的首页密度。保留这两个档位是为了让"卡片内边距/卡间距"在令牌层仍有名字，
 * 不必等下次要调时又去页面里量一个数字回来。
 */
object MilanSpacing {
    val screen = 8.dp
    val card = 20.dp
    val gap = 12.dp
    val section = 26.dp
}

/**
 * 动效令牌：全应用只有"展开/收起""按压""状态变化"三类运动，各自一个规格。
 *
 * 0.4.59 之前整个 UI 层只有电量进度条一处动画，折叠行展开是硬切、chevron 瞬间翻转、
 * 控车键按下没有任何反馈——不是"动效太少"，是**没有反馈**。这里给三类运动各定一个规格，
 * 页面只引用规格，不在组件里写 `tween(300)` 这类随手数字。
 *
 * 取值原则：展开/收起用偏软的弹簧（内容有体积感，不该像开关一样弹一下就完）；
 * 按压用很短的无回弹曲线（按下要跟手，回弹会显得拖）；状态变化用线性缓动（数字/进度条不该抖）。
 */
object MilanMotion {
    /**
     * 折叠行、卡片展开与收起的高度过渡。
     *
     * 单独给一份 `IntSize` 规格：`expandVertically`/`shrinkVertically` 收的是
     * `FiniteAnimationSpec<IntSize>`，和下面的 `Float` 规格不是同一个类型，不能共用一个值。
     */
    val expandSize = spring<IntSize>(dampingRatio = 0.86f, stiffness = 420f)

    /** chevron 翻转、图标切换这类标量过渡。 */
    val expand = spring<Float>(dampingRatio = 0.86f, stiffness = 420f)

    /** 展开内容淡入淡出：比高度变化略短，避免内容先淡出再被裁掉。 */
    const val EXPAND_FADE_MS = 180

    /** 控车键按下：按下立刻到位，松开不回弹。 */
    const val PRESS_MS = 90

    /** 按下时缩到多少：0.96 只传达"按住了"，再小就像按钮坏了。 */
    const val PRESS_SCALE = 0.96f

    /** 电量、续航这类连续数值的过渡。 */
    const val VALUE_MS = 600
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

/**
 * 字号/行高/字距。
 *
 * 每个角色都显式写 `lineHeight`：`Typography(displayLarge = TextStyle(...))` 是**整体替换**
 * 默认值，只写 fontSize 会把 M3 的行高一起丢掉。结果是这里定义的 11 个角色没有行高、
 * 没定义的 4 个角色保留默认行高——同一段文字里行距忽大忽小，中文回退字体在不同机型上
 * 行高又不一样，看起来就是"排版不稳"。行高按字号 1.35~1.5 倍给：大数字收紧（1.11~1.14），
 * 正文放松，标签最紧。
 *
 * `tnum`（等宽数字）铺到所有会承载数值的角色：电量、续航、温度、里程在刷新时数字宽度
 * 不跳，这是"数字在闪"和"数字在更新"的区别。
 *
 * 字距只给大数字负值（数字靠紧才稳）；标签原来带 0.4~0.5sp 正字距，那是拉丁小字的
 * 做法，落到汉字上会把一个词拆成一个个散开的字（"剩 余 续 航"），所以收敛到 0.2sp。
 */
private val MilanTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Light,
        fontSize = 54.sp,
        lineHeight = 60.sp,
        letterSpacing = (-2).sp,
        fontFeatureSettings = "tnum",
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Light,
        fontSize = 42.sp,
        lineHeight = 48.sp,
        letterSpacing = (-1.2).sp,
        fontFeatureSettings = "tnum",
    ),
    // 卡片主数字（充电卡的电量、空调卡的温度）：Light 的笔画到了 30sp 以下会显得发虚，
    // 和旁边 12sp 的 Medium 标签放在一起反而更"轻"。用 Normal 做视觉重量补偿，
    // 让 28~30sp 的主数字和 54sp 的 Light 数字看上去一样重。次级数字不套这一档。
    displaySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum",
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontFeatureSettings = "tnum",
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum",
    ),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum"),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontFeatureSettings = "tnum"),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
    ),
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
