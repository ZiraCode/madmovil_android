package com.ziracode.madmovil.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziracode.madmovil.data.LinesRepository
import com.ziracode.madmovil.data.LocationSource
import com.ziracode.madmovil.data.SearchRepository
import com.ziracode.madmovil.data.StopsRepository
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.domain.LineInfo
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.StopResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** What the map screen shows. */
sealed interface MapMode {
    /** The drawn route and stops of one line, one direction at a time. */
    data class Route(val network: Network, val label: String, val routeId: String?, val direction: Int) : MapMode

    /** Stops around the user, or around wherever the map is moved to. */
    data object Nearby : MapMode

    /** One stop and the vehicles coming to it, refreshed like its board. */
    data class Stop(val stop: StopRef, val name: String?) : MapMode
}

/** Why there is no position for "near me". */
enum class LocationIssue { NO_PERMISSION, DISABLED, NOT_FOUND }

data class MapUiState(
    val loading: Boolean = false,
    val problem: ApiResult.Failure? = null,
    // Route
    val line: LineInfo? = null,
    val direction: Int = 0,
    // Nearby
    val nearby: List<StopResult>? = null,
    val searchedAt: LatLon? = null,
    val me: LatLon? = null,
    val locating: Boolean = false,
    val locationIssue: LocationIssue? = null,
    // Stop
    val board: Board? = null,
    val stopPosition: LatLon? = null,
    /** Bumped when the camera should frame the content again. */
    val frame: Int = 0,
)

/**
 * Loads what each map mode needs. Nearby never touches the network on its
 * own: only after a position is found or the user asks to search an area.
 * [fed]: a pane beside a stop or line screen, which hands over its board or
 * line ([showBoard], [showRoute]) instead of this model asking for them.
 */
class MapViewModel(
    val mode: MapMode,
    private val lines: LinesRepository,
    private val search: SearchRepository,
    private val stops: StopsRepository,
    private val location: LocationSource,
    val fed: Boolean = false,
) : ViewModel() {

    private val _state = MutableStateFlow(MapUiState(direction = (mode as? MapMode.Route)?.direction ?: 0))
    val state: StateFlow<MapUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var lastBoardAttempt: Instant? = null

    init {
        when (mode) {
            is MapMode.Route -> if (!fed) loadRoute()
            MapMode.Nearby -> if (location.hasPermission()) locate() else {
                _state.update { it.copy(locationIssue = LocationIssue.NO_PERMISSION) }
            }
            is MapMode.Stop -> viewModelScope.launch {
                val position = stops.position(mode.stop)
                _state.update { it.copy(stopPosition = position, frame = it.frame + 1) }
            }
        }
    }

    fun loadRoute() {
        val route = mode as? MapMode.Route ?: return
        job?.cancel()
        _state.update { it.copy(loading = true, problem = null) }
        job = viewModelScope.launch {
            val result = lines.line(route.network, route.label, route.routeId)
            _state.update {
                when (result) {
                    is ApiResult.Success -> it.copy(
                        line = result.data,
                        direction = it.direction.coerceIn(0, (result.data.directions.size - 1).coerceAtLeast(0)),
                        loading = false,
                        frame = it.frame + 1,
                    )
                    is ApiResult.Failure -> it.copy(loading = false, problem = result)
                }
            }
        }
    }

    /** Route pane: the line and direction the line screen shows; framed again when either changes. */
    fun showRoute(line: LineInfo, direction: Int) {
        _state.update {
            val d = direction.coerceIn(0, (line.directions.size - 1).coerceAtLeast(0))
            if (it.line === line && it.direction == d) return@update it
            it.copy(line = line, direction = d, loading = false, problem = null, frame = it.frame + 1)
        }
    }

    /** Stop pane: the board the stop screen just got; the first one frames the map. */
    fun showBoard(board: Board) {
        _state.update {
            it.copy(board = board, loading = false, problem = null, frame = if (it.board == null) it.frame + 1 else it.frame)
        }
    }

    fun otherDirection() {
        val count = _state.value.line?.directions?.size ?: return
        if (count < 2) return
        _state.update { it.copy(direction = (it.direction + 1) % count, frame = it.frame + 1) }
    }

    /** "My location": a fresh position, then the stops around it. */
    fun locate() {
        job?.cancel()
        job = viewModelScope.launch {
            if (!location.hasPermission()) {
                _state.update { it.copy(locationIssue = LocationIssue.NO_PERMISSION) }
                return@launch
            }
            if (!location.isEnabled()) {
                _state.update { it.copy(locationIssue = LocationIssue.DISABLED) }
                return@launch
            }
            _state.update { it.copy(locating = true, locationIssue = null, problem = null) }
            val point = location.current()
            if (point == null) {
                _state.update { it.copy(locating = false, locationIssue = LocationIssue.NOT_FOUND) }
                return@launch
            }
            _state.update { it.copy(locating = false, me = point) }
            searchAround(point, NEARBY_RADIUS_M, frame = true)
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) locate() else _state.update { it.copy(locationIssue = LocationIssue.NO_PERMISSION) }
    }

    /** "Search this area": the map centre, with a radius that fits what is on screen. */
    fun searchHere(center: LatLon, radiusM: Int) {
        job?.cancel()
        job = viewModelScope.launch { searchAround(center, radiusM, frame = false) }
    }

    private suspend fun searchAround(center: LatLon, radiusM: Int, frame: Boolean) {
        _state.update { it.copy(loading = true, problem = null) }
        val result = search.nearby(center, radiusM.coerceIn(MIN_RADIUS_M, MAX_RADIUS_M))
        _state.update {
            when (result) {
                is ApiResult.Success -> it.copy(
                    loading = false,
                    nearby = result.data.filter { s -> s.position != null },
                    searchedAt = center,
                    frame = if (frame) it.frame + 1 else it.frame,
                )
                is ApiResult.Failure -> it.copy(loading = false, problem = result)
            }
        }
    }

    /** Runs under repeatOnLifecycle(STARTED): the stop's board every [BOARD_PERIOD], respecting Retry-After. */
    suspend fun pollBoardWhileVisible() {
        val stop = (mode as? MapMode.Stop)?.stop ?: return
        while (true) {
            val wait = lastBoardAttempt?.let { Duration.between(Instant.now(), it.plus(BOARD_PERIOD)).toMillis() } ?: 0
            if (wait > 0) delay(wait)
            lastBoardAttempt = Instant.now()
            _state.update { it.copy(loading = it.board == null) }
            val firstBoard = _state.value.board == null
            when (val result = stops.board(stop)) {
                is ApiResult.Success -> _state.update {
                    it.copy(
                        loading = false,
                        problem = null,
                        board = result.data,
                        frame = if (firstBoard) it.frame + 1 else it.frame,
                    )
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(loading = false, problem = result) }
                    val retryAt = (result as? ApiResult.RateLimited)?.retryAt ?: (result as? ApiResult.Unavailable)?.retryAt
                    retryAt?.let { lastBoardAttempt = maxOf(lastBoardAttempt!!, it.minus(BOARD_PERIOD)) }
                }
            }
        }
    }

    /**
     * Runs under repeatOnLifecycle(STARTED) on a stop map: your position, if
     * permission was already given (this screen never asks). The first fix
     * near the stop frames the map again so both are in view.
     */
    suspend fun followMeWhileVisible() {
        if (mode !is MapMode.Stop || !location.hasPermission()) return
        location.updates(MAX_ACCURACY_M).collect { point ->
            _state.update {
                val first = it.me == null
                val near = it.stopPosition?.let { pos -> MapFragment.distanceM(pos, point) <= NEAR_STOP_M } == true
                it.copy(me = point, frame = if (first && near) it.frame + 1 else it.frame)
            }
        }
    }

    companion object {
        /** On a stop map you are always drawn, but framed with the stop only within this distance. */
        const val NEAR_STOP_M = 1000

        /** Fixes vaguer than this are not drawn on a stop map. */
        const val MAX_ACCURACY_M = 200f
        const val NEARBY_RADIUS_M = 500
        const val MIN_RADIUS_M = 250
        const val MAX_RADIUS_M = 1000
        val BOARD_PERIOD: Duration = Duration.ofSeconds(30)
    }
}
