package com.milan.b01.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.milan.b01.util.AppScopes
import com.milan.b01.work.StatusRefreshWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 小组件/磁贴的生命周期入口。
 *
 * 之前只监听 `MY_PACKAGE_REPLACED`，覆盖安装能重画，但下面三种情况仍会留下旧画面：
 * - 重启后启动器先恢复桌面、App 还没启动，小组件停在重启前的快照；
 * - 换字体/深色模式/语言/屏幕尺寸后，RemoteViews 的排版需要重新组合；
 * - 用户或 App 内入口想主动刷新时，没有一条明确的广播可发。
 *
 * 因此这里补齐 `BOOT_COMPLETED`、`CONFIGURATION_CHANGED` 和显式刷新 action。
 * 只有 boot/显式刷新会顺带拉一次车况；配置变化与覆盖安装只重画，避免无意义的网络请求。
 *
 * 开机与覆盖安装还要“画两遍”：启动器会先恢复上一次的 RemoteViews，再发 APPWIDGET_UPDATE，
 * 第一遍可能落在它恢复之前，于是桌面继续挂着旧版本那排动作（充电/哨兵）。
 */
class WidgetUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val plan = widgetRefreshPlan(intent.action) ?: return
        val appContext = context.applicationContext
        // 广播回调返回后进程可能被回收，用 goAsync + 进程级作用域把刷新跑完。
        val pending = goAsync()
        AppScopes.main.launch {
            try {
                // 先按本地快照重画，保证桌面立刻从旧布局/旧包状态恢复。
                SurfaceRefresher.refreshAll(
                    appContext,
                    secondPassDelayMs = if (plan.secondPass) SECOND_PASS_DELAY_MS else 0L,
                )
                if (plan.refreshStatus) StatusRefreshWorker.refreshNow(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 广播回调里无人接异常；记录后结束，不能让一次刷新失败拖死进程。
                Log.e("Milan", "widget lifecycle refresh failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** 同包内显式刷新：`sendBroadcast(Intent(context, WidgetUpdateReceiver::class.java).setAction(...))`。 */
        const val ACTION_REFRESH_WIDGET = "com.milan.b01.action.REFRESH_WIDGET"

        /**
         * 第二遍重画的间隔。
         *
         * 必须小于 BroadcastReceiver 的 10s 前台预算（还要给车况刷新留时间），
         * 又足够让启动器把组件重新绑回来。
         */
        private const val SECOND_PASS_DELAY_MS = 1200L

        /** 供首页/设置等入口调用，发一条显式广播，不直接依赖 Glance。 */
        fun requestRefresh(context: Context) {
            context.sendBroadcast(
                Intent(context, WidgetUpdateReceiver::class.java).setAction(ACTION_REFRESH_WIDGET),
            )
        }
    }
}

/** 一条生命周期广播要做什么；纯函数便于单测，不依赖 Context/WorkManager。 */
internal data class WidgetRefreshPlan(
    val refreshStatus: Boolean,
    /** 启动器可能还在恢复旧 RemoteViews：再来一遍，确保换成新版本的组合。 */
    val secondPass: Boolean = false,
)

internal fun widgetRefreshPlan(action: String?): WidgetRefreshPlan? = when (action) {
    Intent.ACTION_BOOT_COMPLETED,
    WidgetUpdateReceiver.ACTION_REFRESH_WIDGET,
    -> WidgetRefreshPlan(refreshStatus = true, secondPass = action == Intent.ACTION_BOOT_COMPLETED)

    Intent.ACTION_CONFIGURATION_CHANGED -> WidgetRefreshPlan(refreshStatus = false)

    Intent.ACTION_MY_PACKAGE_REPLACED -> WidgetRefreshPlan(refreshStatus = false, secondPass = true)

    else -> null
}
