package com.milan.b01.ui.home

/**
 * 快捷控车网格的列数判据。
 *
 * 判据是"四个最小可读格子还排不排得下"，不是屏幕宽度断点：
 * 容器宽 >= 4 * 最小格宽 + 3 * 间距 时走四列，否则两列。
 * 只出 4 或 2，不出 3——四个动作排成 3+1 会在第二行留一个孤格。
 *
 * 抽成纯函数是为了能在 JVM 单测里直接断言 360dp / 700dp 两档的列数，
 * 不必起模拟器；Grid 的配置块在 measure 阶段调用它，读的是容器实测宽度。
 */
internal fun quickColumnCount(availableWidthPx: Int, minCellPx: Int, gapPx: Int): Int {
    require(minCellPx > 0) { "minCellPx 必须大于 0" }
    require(gapPx >= 0) { "gapPx 不能为负" }
    val neededForFour = minCellPx.toLong() * COLUMNS_WIDE + gapPx.toLong() * (COLUMNS_WIDE - 1)
    return if (availableWidthPx.toLong() >= neededForFour) COLUMNS_WIDE else COLUMNS_NARROW
}

/** 宽容器下的列数。 */
internal const val COLUMNS_WIDE = 4

/** 窄容器下的列数。 */
internal const val COLUMNS_NARROW = 2
