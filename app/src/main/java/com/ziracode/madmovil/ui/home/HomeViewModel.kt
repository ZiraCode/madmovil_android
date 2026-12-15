package com.ziracode.madmovil.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziracode.madmovil.data.FavoritesStore
import com.ziracode.madmovil.data.LocationSource
import com.ziracode.madmovil.data.SearchRepository
import com.ziracode.madmovil.data.StopsRepository
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.Favorite
import com.ziracode.madmovil.domain.StopResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** Last board of a favourite (kept under later problems, like the stop screen). */
data class FavoriteBoard(val board: Board? = null, val problem: ApiResult.Failure? = null)

sealed interface NearbyState {
    /** Not asked yet, or permission missing: a button asks for it. */
    data object NeedsPermission : NearbyState
    data object Denied : NearbyState
    data object Disabled : NearbyState
    data object Locating : NearbyState
    data object NoLocation : NearbyState
    data class Ready(val stops: List<StopResult>) : NearbyState
    data class Problem(val failure: ApiResult.Failure) : NearbyState
}

/**
 * Home: the favourites with their next arrivals (refreshed every minute
 * while visible, one stop after another) and the stops near the user.
 */
class HomeViewModel(
    private val stops: StopsRepository,
    private val search: SearchRepository,
    private val location: LocationSource,
    val favorites: FavoritesStore,
) : ViewModel() {

    private val _boards = MutableStateFlow<Map<String, FavoriteBoard>>(emptyMap())
    val boards: StateFlow<Map<String, FavoriteBoard>> = _boards.asStateFlow()

    private val _nearby = MutableStateFlow<NearbyState>(
        if (location.hasPermission()) NearbyState.Locating else NearbyState.NeedsPermission,
    )
    val nearby: StateFlow<NearbyState> = _nearby.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** Edit mode shows no arrivals, so the rounds wait until it ends. */
    private val editing = MutableStateFlow(false)

    private var lastRound: Instant? = null
    private var nearbyJob: Job? = null
    private var nearbyLoadedAt: Instant? = null

    fun setEditing(on: Boolean) {
        editing.value = on
    }

    /** Runs under repeatOnLifecycle(STARTED): rounds every [PERIOD] while visible and not editing. */
    suspend fun pollWhileVisible() {
        while (true) {
            editing.first { !it }
            val wait = lastRound?.let { Duration.between(Instant.now(), it.plus(PERIOD)).toMillis() } ?: 0
            if (wait > 0) delay(wait)
            round()
        }
    }

    /** New favourites get their board at once, without waiting for the round. */
    fun loadMissing(list: List<Favorite>) {
        val missing = list.filter { it.stopId !in _boards.value }
        if (missing.isEmpty()) return
        viewModelScope.launch { missing.forEach { load(it) } }
    }

    /** Pull to refresh on the favourites. */
    fun refresh() {
        viewModelScope.launch {
            _refreshing.value = true
            round()
            _refreshing.value = false
        }
    }

    /**
     * The Nearby tab is on screen: locate only if allowed and the list is
     * missing or older than [NEARBY_FRESH] (never when the app opens).
     */
    fun onNearbyShown() {
        if (!location.hasPermission() || nearbyJob?.isActive == true) return
        val at = nearbyLoadedAt
        if (at == null || Duration.between(at, Instant.now()) > NEARBY_FRESH) loadNearby()
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) loadNearby() else _nearby.value = NearbyState.Denied
    }

    fun loadNearby() {
        nearbyJob?.cancel()
        nearbyJob = viewModelScope.launch {
            if (!location.isEnabled()) {
                _nearby.value = NearbyState.Disabled
                return@launch
            }
            _nearby.value = NearbyState.Locating
            val point = location.current()
            if (point == null) {
                _nearby.value = NearbyState.NoLocation
                return@launch
            }
            _nearby.value = when (val result = search.nearby(point)) {
                is ApiResult.Success -> NearbyState.Ready(result.data.take(NEARBY_COUNT))
                is ApiResult.Failure -> NearbyState.Problem(result)
            }
            nearbyLoadedAt = Instant.now()
        }
    }

    private suspend fun round() {
        lastRound = Instant.now()
        favorites.favorites.value.forEach { fav ->
            load(fav)
            delay(SPACING_MS)
        }
    }

    private suspend fun load(fav: Favorite) {
        val result = stops.board(fav.stop)
        _boards.update { map ->
            val previous = map[fav.stopId]
            map + (
                fav.stopId to when (result) {
                    is ApiResult.Success -> FavoriteBoard(result.data, null)
                    is ApiResult.Failure -> FavoriteBoard(previous?.board, result)
                }
            )
        }
    }

    companion object {
        /** Gentler than the stop screen: a list of stops, glanced at. */
        val PERIOD: Duration = Duration.ofSeconds(60)
        private const val SPACING_MS = 250L
        const val NEARBY_COUNT = 5
        private val NEARBY_FRESH: Duration = Duration.ofMinutes(5)
    }
}
