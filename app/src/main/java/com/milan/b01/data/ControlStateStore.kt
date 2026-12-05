package com.milan.b01.data

import android.content.Context
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.WeakHashMap

/**
 * 镜像的进程内唯一提交点，以及可观察的展示快照。
 *
 * 以前每个 store 写完自己 `StatusSnapshotStore.invalidate()`，再靠调用点“记得”
 * `surfaceNotifier.publish(...)`：漏一处，桌面或首页就停在旧帧，而且没人能说清
 * 这次重画是谁要求的。现在所有写路径都以 [commit] 收尾——失效缓存、重算一帧、
 * 更新 [state]、发一条 [Commit]；调用点只表达“写了什么”，不再负责通知。
 *
 * 读路径保持同步：[StatusSnapshotStore.peek] 仍是小组件/磁贴的首帧来源，
 * [state] 只是给已经活着的 UI 用的观察口，不改变任何同步读语义。
 */
internal object ControlStateStore {

    /** 一次提交：[cause] 用于日志归因，[snapshot] 是提交后同一时刻的展示快照。 */
    data class Commit(val cause: String, val snapshot: StatusSnapshot?)

    private val lock = Any()

    /**
     * 每个 Application 一份状态流。
     *
     * 用弱键是为了单测：Robolectric 每个用例可能新建 Application，不能把旧 Context
     * 连同整份快照永久钉在进程里。
     */
    private val states = WeakHashMap<Context, MutableStateFlow<StatusSnapshot?>>()

    private val commitsFlow = MutableSharedFlow<Commit>(
        // replay=1：协调器可能比第一次写入晚启动，留最新一次提交给它补一帧。
        replay = 1,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val commits: SharedFlow<Commit> = commitsFlow.asSharedFlow()

    /**
     * 可观察的展示快照；首次取用时同步从镜像播种，订阅者不会先收到一个假 null。
     *
     * 只给“已经打开的界面”用。小组件/磁贴仍在主线程同步 [StatusSnapshotStore.peek]，
     * 不经过协程，首帧不会被调度延迟。
     */
    fun state(context: Context): StateFlow<StatusSnapshot?> {
        val app = context.applicationContext
        synchronized(lock) {
            states[app]?.let { return it.asStateFlow() }
            val flow = MutableStateFlow(StatusSnapshotStore.peek(app))
            states[app] = flow
            return flow.asStateFlow()
        }
    }

    /**
     * 所有写路径的收尾。
     *
     * 先失效再读：`peek` 的 1 秒缓存不能把刚写进去的相位盖掉。一次 `prefs.all`
     * 组装整帧，和小组件重画读的是同一份投影，不会出现“首页已解锁、桌面还是锁着”。
     */
    fun commit(context: Context, cause: String) {
        val app = context.applicationContext
        StatusSnapshotStore.invalidate()
        val snapshot = StatusSnapshotStore.peek(app)
        val flow = synchronized(lock) {
            states.getOrPut(app) { MutableStateFlow(snapshot) }
        }
        // 值没变就不惊动收集者；提交事件仍发，桌面可能需要因为“队列/错误文案”重画。
        if (flow.value != snapshot) flow.value = snapshot
        commitsFlow.tryEmit(Commit(cause, snapshot))
    }

    /** 单测隔离：丢掉进程内状态流；prefs 由各用例自行清理。 */
    fun resetForTest() {
        synchronized(lock) { states.clear() }
    }
}
