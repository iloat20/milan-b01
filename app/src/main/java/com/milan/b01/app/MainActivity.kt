package com.milan.b01.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.milan.b01.BuildConfig
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanTheme
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // release 版车辆位置/电量/门锁状态属于敏感画面：禁止截屏与最近任务预览。
        // debug 保留截屏，便于联调取证。
        if (!BuildConfig.DEBUG) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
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
            // 回到前台补发"已排队但没跑起来"的控车指令。
            ignoreFailure { AppUseCases.of(this@MainActivity).replayPendingCommands.execute() }
        }
    }
}
