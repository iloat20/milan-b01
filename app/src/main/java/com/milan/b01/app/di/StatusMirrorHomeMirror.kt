package com.milan.b01.app.di

import android.content.Context
import com.milan.b01.data.ControlStateStore
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.ui.home.HomeMirror
import kotlinx.coroutines.flow.StateFlow

/**
 * [HomeMirror] 的实现：把 `StatusMirror` 的静态读取收在一个显式依赖里。
 *
 * 放在 `app.di` 与 `StatusMirrorControlMirror` 同理：`ui/home` 只声明接口，
 * Context 与 data 包的细节留在组合根，ViewModel 单测可以换掉整份镜像。
 */
internal class StatusMirrorHomeMirror(context: Context) : HomeMirror {

    private val appContext = context.applicationContext

    override val state: StateFlow<StatusSnapshot?> = ControlStateStore.state(appContext)

    override fun peek() = StatusMirror.peek(appContext)

    override fun clearControlMessage(vin: String) = StatusMirror.clearControlMessage(appContext, vin)

    override fun clearVerification(label: String, vin: String) =
        StatusMirror.clearVerification(appContext, label, vin)
}
