package com.milan.b01.domain

/**
 * 小组件顶部"车况 HH:mm / 控车 HH:mm"的推送指纹。
 *
 * 这个时间戳是小组件真实消费的字段，但 [StatusSignature] 只覆盖车端遥测：
 * 车况数值没变、只有采集时间往前走时，60 秒节流会判定"内容没变"而不重画，
 * 于是首页已经显示新一帧，桌面还挂着上一分钟的"车况 12:00"。
 *
 * 不能直接塞原始毫秒：首页 30 秒一轮，每次都变，等于每轮都重建 RemoteViews。
 * 小组件只显示到分钟，因此按**显示出来的分钟 + 前缀**分桶——分钟没变时重建也没有
 * 任何可见差异，分钟一变必定重画。这样既补上漏字段，又不把节流退化成每轮全量刷新。
 */
internal object SurfaceFreshnessSignature {

    fun of(updatedAtMs: Long, lastControlAtMs: Long): String {
        val at = maxOf(updatedAtMs, lastControlAtMs)
        if (at <= 0L) return "-"
        // 与 ControlWidget.freshnessLabel 的前缀判定保持一致：
        // 控车时间严格晚于车况时间才显示"控车"，相等时显示"车况"。
        val prefix = if (lastControlAtMs > updatedAtMs) "control" else "status"
        return "$prefix:${at / MINUTE_MS}"
    }

    private const val MINUTE_MS = 60_000L
}
