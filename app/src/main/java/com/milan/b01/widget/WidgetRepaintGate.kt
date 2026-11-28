package com.milan.b01.widget

import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 进程级“首次回前台重画桌面”的门闩。
 *
 * 覆盖安装后桌面小组件不换版，是本项目最容易被当成“功能没改”的现象：启动器保留的是
 * 上一次 `RemoteViews`，而 0.4.7 之前只在 `MY_PACKAGE_REPLACED`/车况刷新时才重画，
 * 用户装完包直接回桌面看，看到的还是旧版本那排（锁/空调/充电/哨兵）。
 *
 * 这里在 App 第一次回到前台时强制全量重画一次：只要用户装完包打开过一次 App，
 * 桌面就一定换成新版本组合出来的内容，不再依赖 ROM 是否转发那条广播。
 *
 * 失败会清掉门闩，下一次回前台再试；协程取消同样复位并继续向上抛。
 * 每进程只成功执行一次，所以不会在每次 onResume 都做一遍 Glance IPC。
 */
internal class WidgetRepaintGate {

    private val done = AtomicBoolean(false)

    suspend fun repaintOnce(block: suspend () -> Unit) {
        if (!done.compareAndSet(false, true)) return
        try {
            block()
        } catch (e: CancellationException) {
            done.set(false)
            throw e
        } catch (e: Throwable) {
            done.set(false)
            throw e
        }
    }
}
