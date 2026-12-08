package com.milan.b01.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.StrictMode
import android.util.Log
import com.milan.b01.BuildConfig
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.data.StatusMirror
import com.milan.b01.map.AmapClient
import com.milan.b01.protocol.ProtocolConfig
import com.milan.b01.protocol.ProtocolEnvironment
import com.milan.b01.util.AppScopes
import com.milan.b01.work.StatusRefreshWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MilanApplication : Application() {
    /**
     * 进程启动时刻。控车队列恢复只处理 “在此之前已经开始的 RUNNING 行”，
     * 避免把 Application.onCreate 之后由 WorkManager 正常拉起的 Worker 误标成 UNCERTAIN。
     */
    private val processStartedAtMs = System.currentTimeMillis()

    override fun onCreate() {
        super.onCreate()
        // :core 没有 BuildConfig（纯 JVM 模块），协议所需的构建期参数由这里注入。
        // 必须在任何网络请求之前完成——onCreate 早于所有 Activity/Worker。
        ProtocolConfig.environment = object : ProtocolEnvironment {
            override val appVersion: String = BuildConfig.PROTOCOL_APP_VERSION
            override val rsaPublicKey: String = BuildConfig.PROTOCOL_RSA_PUBLIC_KEY
        }
        // G4 门禁：debug 构建常驻主线程 IO 检测（只记日志、不崩溃），
        // 用来证明"主线程不做磁盘/网络 IO"这条结论，而不是靠读代码猜。
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .penaltyLog()
                    .build(),
            )
        }
        // 进程被杀时可能留下永远 RUNNING 的控车行。新进程启动即证明旧 Worker 已不在，
        // 先转 UNCERTAIN 交给车况裁决，避免 activeCount 把后续控车永久挡住。
        AppScopes.main.launch {
            withContext(Dispatchers.IO) {
                // 先把旧版无前缀会话值按字段迁移成密文/删除损坏值；迁移失败也不能阻断启动，
                // 读取侧 SessionSecretCodec 仍会 fail-closed。
                runCatching {
                    AppUseCases.of(this@MilanApplication).session.migrateLegacySecrets()
                }.onFailure { Log.w("Milan", "legacy session migration failed", it) }
                // 先预热磁贴镜像：TileService 只能在主线程同步读，
                // 第一次 getSharedPreferences 的磁盘加载放到这里，避免首帧 jank。
                StatusMirror.warm(this@MilanApplication)
                val app = AppUseCases.of(this@MilanApplication)
                // 状态提交 → 桌面重画的收集协程从进程启动就存在：Worker/后台刷新
                // 写完镜像后不必等某个页面先碰到 notifier，小组件才能及时换帧。
                app.startSurfacePipeline()
                val queue = app.controlQueue
                // 恢复前先记下这些行：DAO 只返回影响行数，不能只看计数就重建镜像。
                val staleRunning = queue.runningStartedBefore(processStartedAtMs)
                val recovered = queue.recoverRunningOnProcessStart(processStartedAtMs)
                if (recovered > 0) {
                    // 上一进程留下的“执行中”必须同步转成“结果确认中”，否则镜像要等
                    // PENDING_TTL 过期才会放开按钮，用户会以为指令仍在执行。
                    staleRunning.distinctBy { it.vehicleId to it.commandType }.forEach { row ->
                        StatusMirror.markUncertain(
                            context = this@MilanApplication,
                            label = row.commandType,
                            vin = row.vehicleId,
                            pendingId = row.id,
                        )
                    }
                }
                // 队列与镜像可能被分开清理（清缓存、覆盖安装、上一进程漏写收尾）：
                // 用 DB 活动行校正一次，别让桌面停在“执行中/已排队”的孤儿相位。
                runCatching { app.reconcileControlPhases.execute() }
                    .onFailure { Log.w("Milan", "control phase reconcile failed", it) }
            }
            // 冷启动不再主动重画桌面：覆盖安装/重启由 WidgetUpdateReceiver 的
            // MY_PACKAGE_REPLACED / BOOT_COMPLETED 处理，车况刷新成功或失败也会推一次。
            // 以前这里每次进程启动都额外做一轮 Glance 更新 + 3 个磁贴刷新，属于重复工作。
        }
        // 15 分钟一次的后台车况刷新，供桌面小组件读取。
        StatusRefreshWorker.schedulePeriodic(this)
    }

    /**
     * 系统进入内存压力/后台清理级别时释放地图位图。
     *
     * 不清 `UI_HIDDEN`/`BACKGROUND`：这两级只是切到后台，立刻回前台的概率高，
     * 清掉会让用户看到一次不必要的重新下载。`RUNNING_LOW/CRITICAL` 和
     * `MODERATE/COMPLETE` 才是系统明确在收内存。
     */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val releaseMap = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
        if (releaseMap) AmapClient.trimMemory()
    }
}
