package com.milan.b01.ui.icons

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milan.b01.R
import com.milan.b01.ui.theme.MilanText

/**
 * 折叠行 / 卡片标题 / 卡内状态格 / 控制按钮用的特斯拉式实心 glyph。
 *
 * 空调、充电、车、哨兵、位置来自参考截图；车窗、后备箱、轮圈是按同一套
 * 实心几何补画的，避免卡内 14dp 继续混线稿。
 */
internal fun cardSurfaceImageRes(kind: MilanIconKind): Int? = when (kind) {
    MilanIconKind.Lock -> R.drawable.ic_tesla_lock
    MilanIconKind.Unlock -> R.drawable.ic_tesla_unlock
    MilanIconKind.Snowflake -> R.drawable.ic_tesla_climate
    MilanIconKind.Bolt -> R.drawable.ic_tesla_bolt
    MilanIconKind.Car -> R.drawable.ic_tesla_car
    MilanIconKind.Chart -> R.drawable.ic_tesla_chart
    MilanIconKind.Data -> R.drawable.ic_tesla_trend
    MilanIconKind.Person -> R.drawable.ic_tesla_person
    MilanIconKind.Location -> R.drawable.ic_tesla_arrow
    MilanIconKind.Shield -> R.drawable.ic_tesla_sentry
    MilanIconKind.Tire -> R.drawable.ic_tesla_tire
    MilanIconKind.Window -> R.drawable.ic_tesla_window
    MilanIconKind.WindowClosed -> R.drawable.ic_window_closed
    MilanIconKind.WindowAjar -> R.drawable.ic_window_ajar
    MilanIconKind.WindowHalf -> R.drawable.ic_window_half
    MilanIconKind.Cooling -> R.drawable.ic_climate_snowflake
    MilanIconKind.Fan -> R.drawable.ic_tesla_climate
    MilanIconKind.Defrost -> R.drawable.ic_climate_defrost
    MilanIconKind.Trunk, MilanIconKind.TrunkClosed -> R.drawable.ic_tesla_trunk
    else -> null
}

/**
 * 折叠行 / 卡片标题的实心图标：优先用参考截图描摹的 `ic_tesla_*`，
 * 没有对应资源的 kind 回落到 [MilanIcon]，尺寸由调用方决定。
 */
@Composable
fun MilanCardIcon(
    kind: MilanIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = MilanText,
) {
    val res = cardSurfaceImageRes(kind)
    if (res != null) {
        Image(
            painter = painterResource(res),
            contentDescription = null,
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(tint),
        )
    } else {
        MilanIcon(
            kind = kind,
            modifier = modifier,
            size = size,
            tint = tint,
            strokeWidth = 1.5.dp,
        )
    }
}
