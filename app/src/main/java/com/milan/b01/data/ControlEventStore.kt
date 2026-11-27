package com.milan.b01.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * 控车事件账本的唯一写入口。
 *
 * 写入时机只有三个：前台执行结案、后台 Worker 结案、遥测裁决改判。
 * 三处都用 `pendingId` 作为主键，所以"未确认 → 已确认"是覆盖同一行，而不是多记一次操作。
 *
 * 为什么不复用 `pending_control`：队列终态只留 7 天，这是为了不让按钮永久置灰；
 * 能耗页要回看 30 天以上。两者的保留期是不同的产品约束，不能共用一个 TTL。
 */
class ControlEventStore(
    context: Context,
    database: MilanDatabase = MilanDatabase.get(context),
) {

    private val dao = database.controlEvents()

    /**
     * 记录一次控车结案。
     *
     * @param outcome [ControlEventOutcome] 的三个常量之一。
     * @param atMs 结案时刻；不传则用当前墙钟。
     */
    suspend fun record(
        pendingId: Long,
        vehicleId: String,
        commandType: String,
        outcome: String,
        atMs: Long = System.currentTimeMillis(),
    ) {
        // 老版本入队的 Work 没有 id：没有稳定主键就无法覆盖同一行，宁可少记也不记重复。
        if (pendingId <= 0 || vehicleId.isBlank()) return
        dao.upsert(
            ControlEvent(
                pendingId = pendingId,
                vehicleId = vehicleId,
                commandType = commandType,
                energyKind = ControlEnergyKind.of(commandType).name,
                outcome = outcome,
                atMs = atMs,
            ),
        )
    }

    /**
     * 审计写失败不能反过来影响控车结果。
     *
     * 这是账本，不是主链路：数据库满/锁住时只丢一条统计证据，
     * 绝不能让已经确认成功的指令被外层 catch 改成 FAILED。
     */
    suspend fun recordBestEffort(
        pendingId: Long,
        vehicleId: String,
        commandType: String,
        outcome: String,
        atMs: Long = System.currentTimeMillis(),
    ) {
        try {
            record(pendingId, vehicleId, commandType, outcome, atMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "control event not recorded: $commandType/$outcome", e)
        }
    }

    /** 某个统计窗口内的控车事件，新到旧。 */
    suspend fun since(vin: String, sinceMs: Long): List<ControlEventView> =
        dao.since(vin, sinceMs).map { event ->
            ControlEventView(
                pendingId = event.pendingId,
                commandType = event.commandType,
                // 数据库里是字符串；损坏/旧值时退回 OTHER，不让一条脏记录把整页统计打崩。
                energyKind = runCatching { ControlEnergyKind.valueOf(event.energyKind) }
                    .getOrDefault(ControlEnergyKind.OTHER),
                outcome = event.outcome,
                atMs = event.atMs,
            )
        }

    /**
     * 证据保留期必须**长于**统计窗口（本地窗口 30 天、用户可选 90 天）。
     * 留 120 天：即使窗口切到 90 天，边界上的事件也不会先被清掉。
     */
    suspend fun prune(nowMs: Long = System.currentTimeMillis()) {
        dao.deleteBefore(nowMs - RETENTION_MS)
    }

    suspend fun clear() {
        dao.clear()
    }

    companion object {
        private const val TAG = "ControlEventStore"
        private val RETENTION_MS = TimeUnit.DAYS.toMillis(120)
    }
}
