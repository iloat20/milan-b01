package com.milan.b01.ui.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milan.b01.data.EnergyReport
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.VehicleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class DataUiState(
    val loading: Boolean = false,
    val report: EnergyReport? = null,
    val error: String? = null,
)

/** 数据页：能耗与里程报表。 */
class DataViewModel(application: Application) : AndroidViewModel(application) {

    private val session = SessionRepository(application)
    private val repository = VehicleRepository(session)
    private val _state = MutableStateFlow(DataUiState(loading = true))
    val state: StateFlow<DataUiState> = _state.asStateFlow()
    private var started = false

    fun start() {
        if (started) return
        started = true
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
            val result = runCatching { repository.loadEnergy(vin, stored.selectedCarType) }
            _state.value = result.fold(
                onSuccess = { DataUiState(loading = false, report = it) },
                onFailure = {
                    DataUiState(
                        loading = false,
                        report = _state.value.report,
                        error = it.message ?: "能耗数据加载失败",
                    )
                },
            )
        }
    }
}
