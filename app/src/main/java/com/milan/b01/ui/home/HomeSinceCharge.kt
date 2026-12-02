package com.milan.b01.ui.home

import com.milan.b01.app.di.AppUseCases
import com.milan.b01.domain.LOCAL_RECORD_DAYS
import com.milan.b01.domain.VehicleStatusResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * 首页车辆状态行专用的“自充电后里程”读取。
 *
 * 只扫本地采样、不碰云端：0.4.47 的「用车数据」仍按点开才刷新，
 * 但车辆状态行不能因此冷启动一直空着。读取失败按无数据处理，交给界面显示占位符。
 *
 * 单独放在这里而不是塞进 [HomeViewModel]：那个类已经接近长文件基线，
 * 这段逻辑也不依赖轮询/控车状态。
 */
internal suspend fun MutableStateFlow<HomeUiState>.loadLocalSinceCharge(
    useCases: AppUseCases,
    isCurrent: () -> Boolean,
) {
    if (!isCurrent()) return
    val stored = (try {
        useCases.session.snapshot()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return
    }) ?: return
    val vin = stored.selectedVin.takeIf { it.isNotBlank() } ?: return
    val history = try {
        withContext(Dispatchers.IO) {
            useCases.history.snapshot(vin, LOCAL_RECORD_DAYS, System.currentTimeMillis())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return
    }
    if (!isCurrent()) return
    update { current ->
        val currentVin = current.vehicle?.vin.orEmpty()
        if (currentVin.isNotBlank() && currentVin != vin) {
            current
        } else {
            current.copy(sinceChargeKm = history.sinceCharge?.distanceKm)
        }
    }
}

/**
 * 只在关键节点重读“自充电后”：本次车况已经落成采样后仍为空（首次读跑在落库前）、
 * 充电状态刚翻转，或里程表已经动了。其余轮询不重复扫库。
 */
internal fun reloadSinceChargeIfNeeded(
    result: VehicleStatusResult,
    signedOut: Boolean,
    wasCharging: Boolean?,
    wasOdometer: Double?,
    current: HomeUiState,
    onReload: () -> Unit,
) {
    if (signedOut || result !is VehicleStatusResult.Loaded) return
    val chargingChanged = wasCharging != current.status?.isCharging
    val odometerMoved = wasOdometer != current.status?.odometerKm
    if (!chargingChanged && !odometerMoved && current.sinceChargeKm != null) return
    onReload()
}
