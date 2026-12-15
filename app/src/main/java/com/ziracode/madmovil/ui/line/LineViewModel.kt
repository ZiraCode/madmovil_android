package com.ziracode.madmovil.ui.line

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziracode.madmovil.data.LinesRepository
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.LineInfo
import com.ziracode.madmovil.domain.Network
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LineUiState(
    val line: LineInfo? = null,
    val loading: Boolean = true,
    val problem: ApiResult.Failure? = null,
    /** Index into [LineInfo.directions]. */
    val direction: Int = 0,
    /** Notices folded by default: they can be long and push the stops down. */
    val incidentsExpanded: Boolean = false,
)

/** One line: EMT by label, CRTM by exact routeId. Loaded once (no live data here). */
class LineViewModel(
    private val repository: LinesRepository,
    val network: Network,
    val label: String,
    val routeId: String?,
) : ViewModel() {

    private val _state = MutableStateFlow(LineUiState())
    val state: StateFlow<LineUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = _state.value.copy(loading = true, problem = null)
        viewModelScope.launch {
            val result = repository.line(network, label, routeId)
            _state.value = when (result) {
                is ApiResult.Success -> _state.value.copy(line = result.data, loading = false)
                is ApiResult.Failure -> _state.value.copy(loading = false, problem = result)
            }
        }
    }

    fun toggleIncidents() {
        _state.value = _state.value.copy(incidentsExpanded = !_state.value.incidentsExpanded)
    }

    fun selectDirection(index: Int) {
        _state.value = _state.value.copy(direction = index)
    }
}
