package com.milan.b01.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.unit.ColorProvider
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanError
import com.milan.b01.ui.theme.MilanPrimary
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSuccess
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanSurfacePressed
import com.milan.b01.ui.theme.MilanTertiary

/**
 * 小组件的颜色与圆角：**只从 `ui/theme` 的令牌推导**，不再在 widget 里另写一套字面量。
 *
 * 为什么值得单列一个文件：小组件是唯一"界面代码之外还画界面"的地方，之前 `StatusWidget` /
 * `ControlWidget` 各自写了 8 个 `Color(0xFF…)`，与主题已经漂移——
 * 卡片底色是 `0xFF17171A` 而主题是 `0xFF141416`、告警红是 `0xFFFF6B62` 而主题是 `0xFFFF453A`。
 * 改主题时这些地方不会跟着变，而且没人会注意到两个红差了几个色阶。
 *
 * Glance 的类型（`ColorProvider`）不能直接喂 `Color`，所以这里只做一次转换；
 * 布局代码读 `WidgetTokens.primary` 即可，与界面共用同一个事实来源。
 */
object WidgetTokens {

    /** 组件底色：与界面同一片纯黑。 */
    val background = ColorProvider(MilanBackground)

    /** 胶囊/按钮底（原 `Chip`，0xFF17171A）。 */
    val card = ColorProvider(MilanSurface)

    /** 选中/激活态底（原 `ChipActive`，0xFF26262A）。 */
    val cardActive = ColorProvider(MilanSurfacePressed)

    /** 电量条轨道（原 `Track`，0xFF242427）——比卡片亮一档，10dp 细条才在黑底上看得见。 */
    val track = ColorProvider(MilanBorder)

    /** 主文字/主色。 */
    val primary = ColorProvider(MilanPrimary)

    /** 充电、成功。 */
    val success = ColorProvider(MilanSuccess)

    /** 次要文字。 */
    val secondary = ColorProvider(MilanSecondary)

    /** 第三级文字（单位、时间戳）。 */
    val tertiary = ColorProvider(MilanTertiary)

    /** 失败/告警（原 `Danger` 0xFFFF6B62，主题里是 0xFFFF453A）。 */
    val error = ColorProvider(MilanError)

    /** 胶囊按钮与磁贴式圆角，与界面控件一致。 */
    val radiusTile = MilanRadius.tile

    /** 小组件卡片圆角，与界面卡片一致。 */
    val radiusCard = MilanRadius.card

    /** 电量条圆角（条高 10dp，半径取一半即完全圆头）。 */
    val radiusBar = 5.dp
}
