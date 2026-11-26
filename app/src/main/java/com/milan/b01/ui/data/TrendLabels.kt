package com.milan.b01.ui.data

/**
 * 趋势图横轴的"哪些点显示标签"。
 *
 * 之前每个数据点都渲染一个 `Text`，`Modifier.weight(1f)` 平分宽度：
 * 7 天窗口每格约 46dp 放得下 "11/17"，30 天窗口每格只剩 10dp 左右，
 * 同一个月里的 "11/1" 与 "11/10" 直接叠在一起，横轴变成一团噪点。
 *
 * 规则：最多 [maxTicks] 个标签，首尾必显示（用户要知道曲线从哪天到哪天），
 * 其余按等间隔抽稀。返回的是"要显示标签的下标"，其余下标只留空位占宽，
 * 这样柱子的横向位置不会因为少画标签而错位。
 *
 * 抽成纯函数是为了能直接断言 7 / 30 两档的抽稀结果，不必起模拟器截图比对。
 */
internal fun trendLabelIndices(count: Int, maxTicks: Int = MAX_TREND_TICKS): List<Int> {
    if (count <= 0) return emptyList()
    val ticks = maxTicks.coerceAtLeast(2)
    if (count <= ticks) return (0 until count).toList()

    val last = count - 1
    // 间距取"能覆盖整个区间"的最小整数步长，保证首尾之间均匀。
    val stride = ((last).toDouble() / (ticks - 1)).let { Math.ceil(it).toInt() }.coerceAtLeast(1)
    val indices = ArrayList<Int>(ticks + 1)
    var index = 0
    while (index <= last) {
        indices += index
        index += stride
    }
    // 步长抽稀可能刚好跳过末尾，补上；同时避免与倒数第二个点挤在一起。
    if (indices.last() != last) {
        if (indices.size >= ticks) indices[indices.lastIndex] = last else indices += last
    }
    return indices
}

/** 横轴最多画这么多标签；再多就必然重叠。 */
internal const val MAX_TREND_TICKS = 7
