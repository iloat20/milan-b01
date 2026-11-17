package com.milan.b01.ui.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.data.ChargeSession
import com.milan.b01.data.EnergyPoint
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.SettingsRepository
import com.milan.b01.data.VehicleRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DataUiState(
    val loading: Boolean = false,
    val report: EnergyReport? = null,
    val sessions: List<ChargeSession> = emptyList(),
    val localMileageKm: Double? = null,
    val localEfficiency: Double? = null,
    val mileageTrend: List<EnergyPoint> = emptyList(),
    val socCurve: List<EnergyPoint> = emptyList(),
    val electricityPrice: Double = 0.6,
    val vin: String = "",
    val rangeDays: Int = 7,
    val error: String? = null,
) {
    val weekSessions: List<ChargeSession>
        get() {
            val since = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
            return sessions.filter { it.startMs >= since }
        }

    val rangeSessions: List<ChargeSession>
        get() {
            val since = System.currentTimeMillis() - rangeDays * 24L * 60 * 60 * 1000
            return sessions.filter { it.startMs >= since }
        }

    val weekEnergyKwh: Double get() = weekSessions.sumOf { it.energyKwh }

    /** 按用户设置的电价估算成本。 */
    val localCost: Double get() = weekEnergyKwh * electricityPrice
}

private data class LocalSnapshot(
    val sessions: List<ChargeSession>,
    val mileage: Double?,
    val efficiency: Double?,
    val trend: List<EnergyPoint>,
    val curve: List<EnergyPoint>,
)

/** 数据页：能耗、里程与本地充电记录。 */
class DataViewModel(application: Application) : AndroidViewModel(application) {

    private val session = SessionRepository(application)
    private val repository = VehicleRepository(session)
    private val settings = SettingsRepository(application)
    private val history = HistoryRepository(application)
    private val _state = MutableStateFlow(DataUiState(loading = true))
    val state: StateFlow<DataUiState> = _state.asStateFlow()
    private var started = false

    fun start() {
        if (started) return
        started = true
        refresh()
    }

    /** 切换本地统计窗口（7 / 30 天）。 */
    fun setRange(days: Int) {
        if (days == _state.value.rangeDays) return
        _state.value = _state.value.copy(rangeDays = days)
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            val stored = session.session.first()
            val vin = stored?.selectedVin.orEmpty()
            if (stored == null || vin.isBlank()) {
                _state.value = DataUiState(loading = false, error = "尚未选择车辆")
                return@launch
            }
            val appSettings = withContext(Dispatchers.IO) { settings.settings.first() }
            val days = _state.value.rangeDays
            runCatching {
                withContext(Dispatchers.IO) {
                    val sessions = history.chargeSessions(vin, days, appSettings.batteryKwh)
                    val mileage = history.mileageDelta(vin, days)
                    val efficiency = history.efficiency(vin, days, appSettings.batteryKwh)
                    val trend = history.mileageTrend(vin, days)
                    val curve = history.socSeries(vin, days)
                    LocalSnapshot(sessions, mileage, efficiency, trend, curve)
                }
            }.onSuccess { (sessions, mileage, efficiency, trend, curve) ->
                _state.value = _state.value.copy(
                    vin = vin,
                    sessions = sessions,
                    localMileageKm = mileage,
                    localEfficiency = efficiency,
                    mileageTrend = trend,
                    socCurve = curve,
                    electricityPrice = appSettings.electricityPrice,
                )
            }
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.loadEnergy(vin, stored.selectedCarType) }
            }
            _state.value = result.fold(
                onSuccess = { _state.value.copy(loading = false, report = it, error = null) },
                onFailure = {
                    _state.value.copy(
                        loading = false,
                        error = it.message ?: "能耗数据加载失败",
                    )
                },
            )
        }
    }
}
