package com.milan.b01.app

import android.app.Application
import com.milan.b01.work.StatusRefreshWorker

class MilanApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 15 分钟一次的后台车况刷新，供桌面小组件读取。
        StatusRefreshWorker.schedulePeriodic(this)
    }
}
