package com.milan.b01.spike.appstate

import android.content.Context
import androidx.appstate.datastore.syncToDataStore
import androidx.appstate.statestore.StateStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections

/**
 * 只验证用户要求的两件事，判定全部来自这次运行的真实结果，不来自文档描述。
 *
 * 条件(1) 进程死亡后能否恢复：写入 → 取消驱动 scope（DataStore 随之释放，等价于进程被杀） →
 *         新实例读同一个文件。
 * 条件(2) 小组件受限上下文能否访问：没有 Activity / LifecycleOwner / Compose 组合，
 *         只有 store 引用的普通对象，在后台线程同步读取。
 *
 * 不能证明的部分：Glance 的 provideContent 内部是否可读。那需要真机（本机 adb devices 为空），
 * 因此在结论文档里单独标注为"未验证"，不并进这里的通过项。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StateStorePersistenceSpikeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val storeFile = File(File(context.filesDir, "spike_appstate"), "vehicle_status.json")

    /** alpha03 起持久化名由 key 显式声明，不再等于 qualifiedName。 */
    private val keyName = VehicleStatusKey.name

    private val written = VehicleStatusSnapshot(
        vin = "LFX9A1B2C3D4E5F6",
        soc = 57,
        rangeKm = 312,
        charging = true,
        locked = true,
        updatedAtMs = 1_700_000_000_000L,
    )

    /** 一个 store 与驱动它的 scope 绑定在一起：杀进程 = 取消这个 scope。 */
    private class SyncHandle(val store: StateStore, val scope: CoroutineScope, val job: Job)

    private fun startSync(store: StateStore): SyncHandle {
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val scope = CoroutineScope(
            Dispatchers.Default + SupervisorJob() +
                CoroutineExceptionHandler { _, t -> errors.add(t) },
        )
        val job = scope.launch { store.syncToDataStore(storeFile.absolutePath, scope) }
        return SyncHandle(store, scope, job)
    }

    private fun awaitTrue(what: String, timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < deadline) {
            if (condition()) return
            Thread.sleep(5)
        }
        throw AssertionError("超时未满足：$what（${timeoutMs}ms）")
    }

    /**
     * 直接从磁盘文件读回快照：外层是 JSON 的 Map<String,String>，
     * 内层是按 key 的 qualifiedName 存的快照 JSON。读得出来才算真的落盘。
     */
    private fun persistedSnapshot(): VehicleStatusSnapshot? = runCatching {
        val outer = Json.parseToJsonElement(storeFile.readText()).jsonObject
        val inner = outer[keyName]?.jsonPrimitive?.content ?: return null
        Json.decodeFromString(VehicleStatusSnapshot.serializer(), inner)
    }.getOrNull()

    @Test
    fun `进程死亡后新实例能从同一个文件恢复快照`() = runBlocking {
        storeFile.parentFile?.mkdirs()
        storeFile.delete()

        // 阶段一：写入。写入只会在"恢复闸门"打开后发生（源码事实），故给足时间等落盘。
        val writer = newStore()
        val h1 = startSync(writer)
        writer.setState(VehicleStatusKey, written)
        awaitTrue("快照写入磁盘（能按文件内容反解出同一条快照）", 8_000) {
            persistedSnapshot() == written
        }

        // 阶段二：杀进程——取消驱动 scope，DataStore 随之释放
        h1.job.cancel()
        h1.scope.cancel()
        Thread.sleep(500)

        // 阶段三：新实例冷启动。sync 没跑之前读到的是默认值（这一条是小组件冷启动的风险证据）
        val afterDeath = newStore()
        assertEquals(
            "冷启动、sync 未完成时读到的是默认值，而不是磁盘上的 57",
            VehicleStatusSnapshot.EMPTY,
            afterDeath.getState(VehicleStatusKey).value,
        )

        // 阶段四：跑 sync，等恢复
        val startedAt = System.nanoTime()
        val h2 = startSync(afterDeath)
        try {
            awaitTrue("sync 后恢复出写入的快照", 15_000) {
                afterDeath.getState(VehicleStatusKey).value == written
            }
            val restoreMs = (System.nanoTime() - startedAt) / 1_000_000
            assertEquals(written, afterDeath.getState(VehicleStatusKey).value)
            println("SPIKE_RESTORE_MS=$restoreMs")
        } finally {
            h2.job.cancel()
            h2.scope.cancel()
        }
    }

    @Test
    fun `只有 store 引用的普通对象可在后台线程同步读取`() = runBlocking {
        storeFile.parentFile?.mkdirs()
        storeFile.delete()

        val store = newStore()
        val h = startSync(store)
        try {
            store.setState(VehicleStatusKey, written)
            awaitTrue("先让 store 处于已恢复且已落盘状态", 10_000) {
                store.getState(VehicleStatusKey).value == written && persistedSnapshot() == written
            }

            var observed: VehicleStatusSnapshot? = null
            var readNanos = 0L
            var failure: Throwable? = null
            val reader = Thread {
                try {
                    val probe = WidgetLikeProbe(store)
                    val t0 = System.nanoTime()
                    observed = probe.readSnapshot()
                    readNanos = System.nanoTime() - t0
                } catch (t: Throwable) {
                    failure = t
                }
            }
            reader.start()
            reader.join()

            assertTrue("后台线程读取抛异常：$failure", failure == null)
            assertNotNull(observed)
            assertEquals(written, observed)
            assertTrue("同步读不应有等待，实测 ${readNanos / 1000}us", readNanos < 5_000_000)
            println("SPIKE_WIDGET_READ_US=${readNanos / 1000}")
        } finally {
            h.job.cancel()
            h.scope.cancel()
        }
    }

    /** 只有 store 引用，没有 Context、没有 Lifecycle、没有 Composition —— 小组件侧的最小形态。 */
    private class WidgetLikeProbe(private val store: StateStore) {
        fun readSnapshot(): VehicleStatusSnapshot = store.getState(VehicleStatusKey).value
    }

    // 关于"Glance 的 provideContent 里能不能读"：
    // 曾尝试在本模块手工驱动一个无头 Composition 来复刻 provideContent 的读取形状，
    // 但测试运行时的 compose-runtime 与编译期版本不一致（Composition.setContent 方法签名不同，
    // NoSuchMethodError），无法在此环境稳定复现。故这一条**不记为已验证**：
    // 本模块只证明"没有 UI 上下文也能同步读"，真机 Glance 内部是否可读留待有设备时验证。
}
