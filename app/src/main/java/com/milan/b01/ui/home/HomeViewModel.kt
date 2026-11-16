package com.milan.b01.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.SettingsRepository
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleRepository
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import androidx.glance.appwidget.updateAll
import com.milan.b01.tile.AcTileService
import com.milan.b01.tile.LockTileService
import com.milan.b01.tile.StatusTileService
import com.milan.b01.widget.StatusWidget
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HomeUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val vehicle: Vehicle? = null,
    val status: VehicleStatus? = null,
    val error: String? = null,
    val updatedAtMs: Long = 0L,
    val runningCommand: String? = null,
    val controlMessage: String? = null,
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val session = SessionRepository(application)
    private val vehicles = VehicleRepository(session)
    private val cache = StatusCache(application)
    private val history = HistoryRepository(application)

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var pollJob: Job? = null

    fun start() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            load(initial = true)
            while (isActive) {
                delay(pollIntervalMs())
                load(initial = false)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    fun refresh() = viewModelScope.launch { load(initial = false) }

    /** 下发一条控车指令；成功后立刻刷新一次车况。 */
    fun control(command: ControlCommand) {
        val target = _state.value.vehicle ?: return
        if (_state.value.runningCommand != null) return
        _state.value = _state.value.copy(runningCommand = command.label, controlMessage = null)
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    vehicles.sendControl(target.vin, target.carType, command)
                }
            } catch (e: Exception) {
                e.message ?: "${command.label}失败"
            }
            _state.value = _state.value.copy(runningCommand = null, controlMessage = message)
            load(initial = false)
        }
    }

    fun dismissControlMessage() {
        _state.value = _state.value.copy(controlMessage = null)
    }

    private suspend fun load(initial: Boolean) {
        if (!initial) _state.value = _state.value.copy(refreshing = true)
        try {
            val target = resolveVehicle()
            if (target == null) {
                _state.value = _state.value.copy(loading = false, refreshing = false, error = "账号下没有可用的车辆")
                return
            }
            val status = withContext(Dispatchers.IO) { vehicles.loadStatus(target.vin, target.carType) }
            withContext(Dispatchers.IO) {
                cache.write(status, target.nickname.ifBlank { "我的 B01" })
                history.record(status)
                runCatching { StatusWidget().updateAll(getApplication()) }
                StatusTileService.refresh(getApplication())
                AcTileService.refresh(getApplication())
                LockTileService.refresh(getApplication())
            }
            _state.value = _state.value.copy(
                loading = false,
                refreshing = false,
                vehicle = target,
                status = status,
                error = null,
                updatedAtMs = status.capturedAtMs,
            )
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                loading = false,
                refreshing = false,
                error = e.message ?: "读取车况失败",
            )
        }
    }

    private suspend fun resolveVehicle(): Vehicle? {
        _state.value.vehicle?.let { return it }
        val stored = session.session.first()
        val list = withContext(Dispatchers.IO) { vehicles.listVehicles() }
        val picked = list.firstOrNull { it.vin == stored?.selectedVin } ?: list.firstOrNull() ?: return null
        session.selectVehicle(picked.vin, picked.carType, picked.nickname)
        _state.value = _state.value.copy(vehicle = picked)
        return picked
    }

    /** 首页轮询间隔跟随"我的 → 首页刷新"设置，改动后下一轮生效。 */
    private suspend fun pollIntervalMs(): Long {
        val seconds = runCatching { SettingsRepository(getApplication()).snapshot().pollSeconds }
            .getOrDefault(com.milan.b01.data.AppSettings.DEFAULT_POLL_SECONDS)
        return seconds.coerceIn(5, 600) * 1000L
    }
}
