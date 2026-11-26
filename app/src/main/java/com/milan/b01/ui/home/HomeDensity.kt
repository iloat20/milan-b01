package com.milan.b01.ui.home

import androidx.compose.ui.unit.dp

/**
 * 首页卡片密度：0.3.77 把卡片内边距、卡间距和分组间距统一收一档。
 *
 * 只压缩“容器留白”，不动触控目标：快捷动作仍保留 64dp 的网格判据，
 * 主控制瓦片至少 48dp 高，文字仍按 Material 字号，避免为了多塞卡片把字挤没。
 */
internal object HomeDensity {
    /** 单张卡片的四周内边距。 */
    val card = 14.dp

    /** 卡片之间的间距。 */
    val gap = 8.dp

    /** 分组标题上方的间距。 */
    val section = 16.dp

    /** 卡片标题与内容之间的距离。 */
    val head = 10.dp

    /** 卡片内相邻两行的距离。 */
    val row = 6.dp

    /** 状态格/胎压格的横向内边距。 */
    val cellHorizontal = 10.dp

    /** 状态格/胎压格的纵向内边距。 */
    val cellVertical = 8.dp
}
