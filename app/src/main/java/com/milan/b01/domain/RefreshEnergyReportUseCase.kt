package com.milan.b01.domain

import androidx.tracing.trace
import com.milan.b01.data.EnergyDataQuality
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.HistorySnapshot
import com.milan.b01.data.ServerChargeSession
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.VehicleRepository
import com.milan.b01.data.energyDataQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 本地记录的固定统计窗口（天）；不再由界面切换，避免和服务端的 7 天 / 6 周统计混为一谈。 */
const val LOCAL_RECORD_DAYS = 30

/** 一台车的寻址信息：车架号 + 车型（接口里两者必须成对出现）。 */
data class VehicleId(val vin: String, val carType: String)

/** 本地快照失败时的文案（网络成功时也要保留这条，别被"远程拿到了"顺手清掉）。 */
const val LOCAL_SNAPSHOT_ERROR = "本地充电记录读取失败"

/**
 * 数据页一次刷新的结果，**不可变**。
 *
 * 之前这些字段直接散在 `DataUiState.copy(...)` 里，ViewModel 既是编排者又是映射者：
 * 哪一步失败留下哪条错误文案、哪些字段该保留旧值，全靠两处 `update {}` 的书写顺序。
 * 现在编排结果一次性返回，ViewModel 只剩"把结果翻成界面状态"。
 */
data class EnergyReportResult(
    /** 实际使用的车架号；未选车时为空。 */
    val vin: String,
    /** 远程报表；远程失败为 null（调用方可以继续显示上一次的报表）。 */
    val report: EnergyReport?,
    /** 本地快照；本地读取失败为 null。 */
    val snapshot: HistorySnapshot?,
    val rangeDays: Int,
    val nowMs: Long,
    val quality: EnergyDataQuality,
    /** 服务端充电历史；`null` 表示本轮没取到（失败或未选车），空列表表示服务端确认没有记录。 */
    val serverChargeSessions: List<ServerChargeSession>? = null,
    /** 服务端充电历史单独失败的原因；不覆盖能耗报表的 [remoteError]。 */
    val chargeHistoryError: String? = null,
    val localError: String? = null,
    val remoteError: String? = null,
    val noVehicleSelected: Boolean = false,
) {
    /** 本地统计是否可用（决定界面是否还画本地卡片）。 */
    val hasLocalData: Boolean
        get() = snapshot != null
}

/**
 * 数据页的唯一取数入口：读 Session → 本地快照 → 远程能耗。
 *
 * 三步都保留 `trace` 段名（与 `docs/perf-and-stats-spec.md` 的分段计时一致），
 * 所以把编排搬到这里之后，Perfetto 里的 `readSession/localSnapshot/remoteEnergy`
 * 仍然能单独看到耗时，不需要回到 ViewModel 里找。
 *
 * 这里刻意不读 `SettingsRepository`：数据页的每个数字只来自服务端字段或本地原始采样，
 * 电价/电池容量不参与任何展示统计。以前为了一个没有消费方的 `AppSettings` 字段先读 DataStore，
 * 读失败还会把整页降级成空态，属于假依赖。
 *
 * 远程能耗的"三级兜底"仍在 [VehicleRepository.loadEnergy] 内部：
 * 近三年明细 → 不带时间范围的明细（取字段更全的一份）→ 构成/排行缺省（增强项单独失败不致命）。
 */
class RefreshEnergyReportUseCase(
    private val session: SessionRepository,
    private val history: HistoryRepository,
    private val vehicles: VehicleRepository,
) {

    /**
     * @param rangeDays 本地记录窗口，默认固定 [LOCAL_RECORD_DAYS]；车端统计不受它影响。
     * @param vehicleId 显式指定车辆；为 null 时用会话里选中的那台（数据页就是这种用法）。
     * @param nowMs 本次刷新的时间基准；窗口聚合与远程取数用同一个"现在"，避免跨步骤漂移。
     */
    suspend fun execute(
        rangeDays: Int = LOCAL_RECORD_DAYS,
        vehicleId: VehicleId? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): EnergyReportResult {
        val days = rangeDays.coerceIn(1, 365)
        // DataStore 文件损坏/IO 异常以前会把进程带崩，这里统一转成"未选车"或错误文案。
        val stored = trace("readSession") {
            capture { session.session.first() }.getOrNull()
        }
        val vin = vehicleId?.vin?.takeIf { it.isNotBlank() } ?: stored?.selectedVin.orEmpty()
        if (stored == null || vin.isBlank()) {
            return EnergyReportResult(
                vin = vin,
                report = null,
                snapshot = null,
                rangeDays = days,
                nowMs = nowMs,
                quality = EnergyDataQuality.EMPTY,
                noVehicleSelected = true,
            )
        }
        val carType = vehicleId?.carType?.takeIf { it.isNotBlank() } ?: stored.selectedCarType

        // 本地快照与远程能耗互不依赖，并行跑：以前"查本地库 → 三轮网络"串起来，
        // 数据库在低端机上一次窗口聚合就要上百毫秒，正好把远程请求白白推后。
        return coroutineScope {
            val localTask = async {
                trace("localSnapshot") {
                    capture { withContext(Dispatchers.IO) { history.snapshot(vin, days, nowMs) } }
                }
            }
            // 远程失败不抛：本地数据仍然可用，界面据此降级为"仅本地"。
            val remoteTask = async {
                trace("remoteEnergy") {
                    capture { withContext(Dispatchers.IO) { vehicles.loadEnergy(vin, carType, nowMs) } }
                }
            }
            // 充电历史单独一路：它失败不能把能耗报表一起打成“仅本地”。
            val chargeTask = async {
                trace("remoteChargeHistory") {
                    capture {
                        withContext(Dispatchers.IO) {
                            vehicles.loadChargeHistory(vin, carType, days, nowMs)
                        }
                    }
                }
            }
            // 逐段行程与本地采样重建已从数据页删除：不再请求云端行程接口，也不读本机行程表。
            // 数据页只保留充电、自上次充电与里程；Trip 模型/表仍作为历史兼容层存在。
            val snapshot = localTask.await().getOrNull()
            val remote = remoteTask.await()
            val charge = chargeTask.await()

            EnergyReportResult(
                vin = vin,
                report = remote.getOrNull(),
                snapshot = snapshot,
                rangeDays = days,
                nowMs = nowMs,
                quality = energyDataQuality(remote.getOrNull(), snapshot),
                serverChargeSessions = charge.getOrNull(),
                chargeHistoryError = charge.exceptionOrNull()?.let { it.message ?: "充电历史加载失败" },
                localError = if (snapshot == null) LOCAL_SNAPSHOT_ERROR else null,
                remoteError = remote.exceptionOrNull()?.let { it.message ?: "能耗数据加载失败" },
            )
        }
    }

    /** 取消不是失败：切页/退出导致的取消继续向上抛，其余异常折叠成结果里的一条文案。 */
    private inline fun <T> capture(block: () -> T): Result<T> =
        runCatching(block).onFailure { if (it is CancellationException) throw it }
}
