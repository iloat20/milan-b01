package com.milan.b01.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme
import com.milan.b01.util.AppScopes
import com.milan.b01.util.ignoreFailure
import com.milan.b01.widget.SurfaceRefresher
import com.milan.b01.widget.WidgetRepaintGate
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 允许系统截屏/录屏与最近任务预览；车况画面不再做 FLAG_SECURE 拦截。
        applyEdgeToEdge()
        setContent {
            MilanTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MilanBackground) {
                    MilanRoot()
                }
            }
        }
    }

    /**
     * 边到边 + **固定深色系统栏**。
     *
     * 不用 `enableEdgeToEdge()` 的 auto 策略：auto 跟随系统浅色/深色模式切换状态栏图标明暗，
     * 而这套 UI 永远是纯黑。系统处在浅色模式时，auto 会把栏刷成浅底深字，退出/进入应用的那一帧
     * 就会看到一条亮带（用户感知就是"闪屏"）。这里显式把两条栏都钉成深色、图标永远为白。
     */
    private fun applyEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    /**
     * 回到前台时补发"已排队但没跑起来"的控车指令。
     *
     * 放在 [onResume] 而不是 Compose 侧的生命周期观察：这里不依赖界面是否已经组合完成，
     * 冷启动/切回桌面再回来都会走到，且 Activity 一定随进程存活。
     * 失败不弹窗——补发只是兜底，用户看到的仍然是磁贴/小组件上的"已排队 / 执行中"。
     */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            // 覆盖安装后启动器可能还挂着旧版本的 RemoteViews（桌面继续显示锁/空调/充电/哨兵）。
            // 第一次回前台强制全量重画一次：用户装完包打开 App，桌面就一定换成新组合。每进程只做一次。
            ignoreFailure {
                widgetRepaintGate.repaintOnce {
                    SurfaceRefresher.refreshAll(applicationContext)
                }
            }
            // 回到前台补发"已排队但没跑起来"的控车指令。
            ignoreFailure { AppUseCases.of(this@MainActivity).replayPendingCommands.execute() }
        }
    }

    /**
     * 离开 App 时把首页最后一帧推到桌面。
     *
     * [onResume] 的进程级门闩只保证“装完新包第一次打开”会换版；用户真正看小组件
     * 是在按 Home 回到桌面之后。解锁/开空调这类状态可能在本进程第一次 onResume
     * 之后才变化，若这一轮状态刷新恰好在 60 秒节流窗口内，桌面就会停在旧锁态。
     *
     * 这里用进程级作用域而不是 lifecycleScope：Activity 正在停止，生命周期作用域
     * 随时可能被取消；重画只是一个很短的 Glance IPC，必须让它跑完。
     */
    override fun onStop() {
        super.onStop()
        // 配置变更/分屏重建不算“离开 App”，避免旋转屏幕也做一遍无意义的重画。
        if (isChangingConfigurations) return
        AppScopes.main.launch {
            ignoreFailure { SurfaceRefresher.refreshAll(applicationContext) }
        }
    }

    private companion object {
        /** 进程级门闩；Activity 每次重建都共用同一个实例，重画只发生在本进程的第一次 onResume。 */
        val widgetRepaintGate = WidgetRepaintGate()
    }
}
