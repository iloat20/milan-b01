package com.milan.b01.ui.home

import com.milan.b01.data.StatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * 首页需要的镜像读取口。
 *
 * ViewModel 以前直接 `StatusMirror.peek(getApplication())`：一来把 Context 藏进 ViewModel，
 * 二来首页、小组件、磁贴各自读同一份 SharedPreferences，却无法在单测里替换。
 * 现在只声明"首页需要什么"，实现见 `app/di/StatusMirrorHomeMirror`。
 */
interface HomeMirror {

    /** 进程内可观察快照；小组件/磁贴写入后，开着的首页不必等下一次轮询。 */
    val state: StateFlow<StatusSnapshot?>

    /** 当前车况快照；首帧预载与控车后同步都读它。 */
    fun peek(): StatusSnapshot?

    /** 清掉指定 VIN 的控车反馈文案。 */
    fun clearControlMessage(vin: String)

    /** 清掉指定 label 的待确认记录；附加集合里还有 WAITING 时由实现负责顶上。 */
    fun clearVerification(label: String, vin: String)
}

/**
 * 首帧 seed 专用：`StatusMirror.peek()` 读 SharedPreferences，首次 `getSharedPreferences`
 * 可能触发磁盘加载。这个调用发生在 Main 上，必须挪到 IO；首页其他同步读保持原样，
 * 因为那些路径在已有帧里、且需要和当前状态同帧比较。
 */
internal suspend fun HomeMirror.peekOnIo(): StatusSnapshot? =
    withContext(Dispatchers.IO) { peek() }
