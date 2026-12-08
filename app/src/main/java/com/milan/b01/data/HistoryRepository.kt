package com.milan.b01.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * 本地车况历史：为充电曲线、里程统计提供数据。
 *
 * 采样由前台轮询与后台刷新共同写入，写入前按充电状态做疏密控制，避免无意义膨胀。
 * 统计口径全部在 :core 的 `HistoryAggregator` 里（纯函数、可脱离 Room 测试），
 * 这里只负责查询窗口与事务。
 */
class HistoryRepository(private val context: Context) {

    private val dao = MilanDatabase.get(context).samples()

    /** 控车事件账本：与采样共用同一个数据库，但保留期独立（120 天）。 */
    private val eventStore by lazy { ControlEventStore(context) }

    /** 清理路径要读一次保留天数；复用同一个实例，避免每次清理都新建 Repository。 */
    private val settings by lazy { SettingsRepository(context) }

    /**
     * 过期清理的进程级后台作用域。
     *
     * 清理不是采样写入的一部分：它只删过期行，失败也不影响本次采样。
     * 放在 `record()` 的调用链里会让当天第一次刷新等一次 DELETE，故单独丢到 IO。
     */
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 记录一次车况快照（自动去重、自动清理过期数据）。
     *
     * 快速判重在事务外完成；真正的读-改-写在事务里再复核一遍。
     * 前台轮询与后台 Worker 可能同时写入，没有事务内复核时两边都会看到"上一条"，
     * 从而插入重复采样。
     */
    suspend fun record(status: VehicleStatus) {
        // 没有 VIN 的采样永远查不回来（数据页按当前 VIN 查询），只会在库里越积越多。
        if (status.vin.isBlank()) return
        val soc = status.soc ?: return
        // 快速路径：先在事务外判断这条会不会落库。空闲时 30 秒一轮的轮询大多数
        // 会在这里返回，不再读设置、不再开 Room 写事务。
        if (!shouldInsert(dao.latest(status.vin), status, soc)) return
        // 并发时两个入口都可能通过上面的快速判断，所以事务内还要再复核一次。
        val inserted = MilanDatabase.get(context).withTransaction {
            recordLocked(status, soc)
        }
        // 只有真写进去一行才考虑清理；清理本身异步执行，不挡本次刷新返回。
        if (inserted) {
            cleanupScope.launch {
                try {
                    cleanupIfDue()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 清理失败不影响本次采样；进程重启后的首次插入会再试。
                }
            }
        }
    }

    /**
     * 采样去重/节流规则。
     *
     * 充电中 5 分钟一条、空闲 30 分钟一条；状态变化（充电状态或 SOC 跨 1%）时
     * 最快 1 分钟一条。事务外快速判断与事务内复核共用这一处，避免两份规则漂移。
     */
    private fun shouldInsert(last: StatusSample?, status: VehicleStatus, soc: Double): Boolean {
        if (last == null) return true
        val changed = last.charging != status.isCharging || abs(last.soc - soc) >= 1.0
        val interval = status.capturedAtMs - last.atMs
        // 服务端时间回退/同一秒的乱序快照：不能用负区间做“节流”，否则充电开始/结束
        // 这类状态翻转会被当成“距离上一条太近”丢掉。只有完全相同的快照才去重。
        if (interval <= 0L) return changed
        val minInterval = if (status.isCharging) CHARGING_INTERVAL_MS else IDLE_INTERVAL_MS
        if (!changed && interval < minInterval) return false
        if (changed && interval < MIN_INTERVAL_MS) return false
        return true
    }

    /** @return 是否真的插了一条采样（去重/节流命中时返回 false）。 */
    private suspend fun recordLocked(status: VehicleStatus, soc: Double): Boolean {
        if (!shouldInsert(dao.latest(status.vin), status, soc)) return false
        dao.insert(
            StatusSample(
                vin = status.vin,
                atMs = status.capturedAtMs,
                soc = soc,
                charging = status.isCharging,
                rangeKm = status.rangeKm,
                odometerKm = status.odometerKm,
            ),
        )
        return true
    }

    /**
     * 过期清理：放在 Room 事务之外。
     *
     * 清理需要读保留天数（DataStore 是文件 IO），DELETE 也不需要和插入原子；以前两步都挤在写事务里，
     * 让写锁跨越一次磁盘等待。改成「每个进程最多一天清一次」，对留存窗口（60/90 天）没有可见影响。
     */
    private suspend fun cleanupIfDue() {
        val nowMs = System.currentTimeMillis()
        val previous = lastCleanupMs.get()
        if (nowMs - previous < CLEANUP_INTERVAL_MS) return
        // 先 CAS 占位再删除：两个入口（首页轮询 / 后台 Worker）并发进来时，只有一个能成功。
        if (!lastCleanupMs.compareAndSet(previous, nowMs)) return
        var completed = false
        try {
            val retentionDays = runCatching { settings.snapshot().retentionDays }
                .getOrDefault(AppSettings.DEFAULT_RETENTION_DAYS)
            // 比保留窗口多留 12 小时：HistoryAggregator 的跨会话回看要用到窗口起点之前的数据，
            // 否则刚跨过 30 天边界的那次充电会失去起始 SOC。
            // 用墙钟而不是 status.capturedAtMs：采样 atMs 是本机时钟；车端时钟快一天就会把
            // 一天前的有效采样当成过期直接删掉，慢一天则永远不清理。
            dao.deleteOlderThan(nowMs - retentionDays * DAY_MS - SESSION_LOOKBACK_MS)
            // 事件账本按自己的 120 天保留期清理，不跟采样窗口绑定。
            eventStore.prune(nowMs)
            completed = true
        } finally {
            // 删除失败/取消时把占位退回，下一次插入还能再试，而不是等 24 小时或重启进程。
            if (!completed) lastCleanupMs.compareAndSet(nowMs, previous)
        }
    }

    /**
     * 数据页所需的全部统计，一次查询取齐。
     *
     * 窗口选取与聚合细节见 [HistoryAggregator]：那里同时被守恒律测试直接调用，
     * 保证「查询取多宽」与「聚合用多宽」是同一套常量。
     */
    suspend fun snapshot(
        vin: String,
        days: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): HistorySnapshot {
        val queryFromMs = HistoryAggregator.queryFrom(days, nowMs)
        val all = dao.since(vin, queryFromMs)
        val events = eventStore.since(vin, queryFromMs)
        return HistoryAggregator.aggregate(
            samples = all,
            days = days,
            nowMs = nowMs,
            vin = vin,
            controlEvents = events,
        )
    }

    suspend fun clear() {
        dao.clear()
        eventStore.clear()
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val CHARGING_INTERVAL_MS = 5 * 60_000L
        const val IDLE_INTERVAL_MS = 30 * 60_000L
        const val MIN_INTERVAL_MS = 60_000L

        /** 与 HistoryAggregator 的充电会话回看余量保持一致。 */
        const val SESSION_LOOKBACK_MS = 12 * 60 * 60_000L

        /** 过期清理的最小间隔。 */
        const val CLEANUP_INTERVAL_MS = 24 * 60 * 60_000L

        /** 进程级清理节流；compareAndSet 保证两个入口并发时只有一个真的去删。 */
        private val lastCleanupMs = AtomicLong(0L)
    }
}
