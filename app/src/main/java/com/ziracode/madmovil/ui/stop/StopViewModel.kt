package com.ziracode.madmovil.ui.stop

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziracode.madmovil.data.LineCatalog
import com.ziracode.madmovil.data.ScheduleRange
import com.ziracode.madmovil.data.StopMapper
import com.ziracode.madmovil.data.StopsRepository
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.CrtmStopLabels
import com.ziracode.madmovil.domain.CrtmStopLine
import com.ziracode.madmovil.domain.EmtStopInfo
import com.ziracode.madmovil.domain.StopConnections
import com.ziracode.madmovil.domain.StopLines
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.StopSchedule
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class StopUiState(
    /** Last board received: it stays on screen under any later problem. */
    val board: Board? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val problem: ApiResult.Failure? = null,
    /** Device time of the last successful load. */
    val updatedAt: Instant? = null,
    /** Only this line on the board (null = all). */
    val lineFilter: String? = null,
)

/** State of a load-once panel (timetable, lines, transfers). */
data class PanelState<T>(
    val data: T? = null,
    val loading: Boolean = false,
    val problem: ApiResult.Failure? = null,
)

/** Which timetable range the user picked. */
enum class ScheduleChoice { NEXT, TODAY, TOMORROW }

/**
 * One stop: the arrivals board, refreshed every 30 s while the screen is
 * visible (the server micro-caches 30 s: faster gives no fresher data and
 * spends the EMT quota; after a 429/503 it waits for Retry-After), plus the
 * panels loaded on first view: timetable (CRTM), lines, transfers.
 */
class StopViewModel(
    private val repository: StopsRepository,
    val stop: StopRef,
    private val catalog: LineCatalog,
    private val clock: () -> Instant = Instant::now,
) : ViewModel() {

    private val _state = MutableStateFlow(StopUiState())
    val state: StateFlow<StopUiState> = _state.asStateFlow()

    private val _emtInfo = MutableStateFlow(PanelState<EmtStopInfo>())
    val emtInfo: StateFlow<PanelState<EmtStopInfo>> = _emtInfo.asStateFlow()

    private val _schedule = MutableStateFlow(PanelState<StopSchedule>())
    val schedule: StateFlow<PanelState<StopSchedule>> = _schedule.asStateFlow()

    private val _connections = MutableStateFlow(PanelState<StopConnections>())
    val connections: StateFlow<PanelState<StopConnections>> = _connections.asStateFlow()

    private val _crtmLabels = MutableStateFlow(PanelState<CrtmStopLabels>())

    /**
     * Lines of a CRTM stop: the stop's own list (a night bus that does not run
     * now is still there) plus any line on the board, resolved against the
     * catalogue. Recomputed when the board or the catalogue changes.
     */
    val crtmLines: StateFlow<PanelState<List<CrtmStopLine>>> =
        combine(_crtmLabels, _state, catalog.palette) { labels, ui, _ ->
            val arrivals = ui.board?.arrivals.orEmpty()
            val all = StopLines.union(labels.data?.lines.orEmpty(), arrivals.map { it.line })
            val known = labels.data != null || (labels.problem != null && all.isNotEmpty())
            val data = if (known) {
                StopMapper.crtmStopLines(
                    stopCode = stop.code,
                    labels = all,
                    municipality = labels.data?.municipality ?: ui.board?.municipality,
                    boardNetworks = arrivals.associate { it.line to it.network },
                    catalog = catalog.crtmLines(),
                )
            } else {
                null
            }
            PanelState(data, labels.loading, labels.problem)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, PanelState())

    /** Next hours of the timetable, for the next pass of each line (CRTM). */
    private val _upcoming = MutableStateFlow(PanelState<StopSchedule>())
    val upcoming: StateFlow<PanelState<StopSchedule>> = _upcoming.asStateFlow()
    private var upcomingAt: Instant? = null

    /** Selected tab, kept across rotation. */
    var selectedTab: Int = 0

    var scheduleChoice: ScheduleChoice = ScheduleChoice.NEXT
        private set

    private val loadLock = Mutex()
    private var scheduleJob: Job? = null

    /** Last request, successful or not: the poll period counts from it. */
    @Volatile
    private var lastAttemptAt: Instant? = null

    init {
        // EMT stop detail is one cached call and gives the address for the header.
        if (stop is StopRef.Emt) loadEmtInfo()
        // CRTM: the stop's line list, for the filter chips and the Lines tab.
        if (stop is StopRef.Crtm) loadCrtmLines()
    }

    /**
     * Polls until the calling coroutine is cancelled: the activity runs it
     * with repeatOnLifecycle(STARTED), so polling stops in the background.
     * Coming back to a board younger than the period does not reload at once.
     */
    suspend fun pollWhileVisible() {
        delay(remainingWaitMs())
        while (true) {
            load()
            delay(remainingWaitMs())
        }
    }

    fun refreshNow() {
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            load()
            _state.update { it.copy(refreshing = false) }
        }
    }

    fun filterLine(line: String?) = _state.update { it.copy(lineFilter = line) }

    fun loadEmtInfo(force: Boolean = false) {
        val emt = stop as? StopRef.Emt ?: return
        loadPanel(_emtInfo, force) { repository.emtInfo(emt) }
    }

    fun loadCrtmLines(force: Boolean = false) {
        val crtm = stop as? StopRef.Crtm ?: return
        loadPanel(_crtmLabels, force) {
            repository.crtmLabels(crtm).also { result ->
                // A new line missing from the stored catalogue: reload it (the palette flow redraws).
                if (result is ApiResult.Success) viewModelScope.launch { catalog.ensureKnows(result.data.lines) }
            }
        }
    }

    /** The next [UPCOMING_WINDOW_MIN] of timetable; reloaded once it is older than [UPCOMING_MAX_AGE]. */
    fun loadUpcoming(force: Boolean = false) {
        val crtm = stop as? StopRef.Crtm ?: return
        val old = upcomingAt?.let { Duration.between(it, clock()) > UPCOMING_MAX_AGE } ?: false
        loadPanel(_upcoming, force || old) {
            repository.schedule(crtm, ScheduleRange.Window(UPCOMING_WINDOW_MIN)).also {
                if (it is ApiResult.Success) upcomingAt = clock()
            }
        }
    }

    fun loadConnections(force: Boolean = false) = loadPanel(_connections, force) { repository.connections(stop) }

    fun selectSchedule(choice: ScheduleChoice, force: Boolean = false) {
        val crtm = stop as? StopRef.Crtm ?: return
        if (!force && choice == scheduleChoice && (_schedule.value.data != null || _schedule.value.loading)) return
        scheduleChoice = choice
        val today = LocalDate.now(MADRID)
        val range = when (choice) {
            ScheduleChoice.NEXT -> ScheduleRange.Window(SCHEDULE_WINDOW_MIN)
            ScheduleChoice.TODAY -> ScheduleRange.Day(today)
            ScheduleChoice.TOMORROW -> ScheduleRange.Day(today.plusDays(1))
        }
        scheduleJob?.cancel()
        _schedule.value = PanelState(loading = true)
        scheduleJob = viewModelScope.launch {
            _schedule.value = when (val result = repository.schedule(crtm, range)) {
                is ApiResult.Success -> PanelState(result.data)
                is ApiResult.Failure -> PanelState(problem = result)
            }
        }
    }

    private fun <T> loadPanel(
        target: MutableStateFlow<PanelState<T>>,
        force: Boolean,
        call: suspend () -> ApiResult<T>,
    ) {
        val current = target.value
        if (current.loading || (!force && current.data != null)) return
        target.value = current.copy(loading = true, problem = null)
        viewModelScope.launch {
            target.value = when (val result = call()) {
                is ApiResult.Success -> PanelState(result.data)
                is ApiResult.Failure -> PanelState(data = current.data, problem = result)
            }
        }
    }

    private suspend fun load() = loadLock.withLock {
        lastAttemptAt = clock()
        when (val result = repository.board(stop)) {
            is ApiResult.Success -> _state.update {
                it.copy(board = result.data, loading = false, problem = null, updatedAt = clock())
            }
            is ApiResult.Failure -> _state.update { it.copy(loading = false, problem = result) }
        }
    }

    /** Time to the next load: the poll period, or longer if the server asked to wait. */
    private fun remainingWaitMs(): Long {
        val now = clock()
        val current = _state.value
        val retryAt = when (val problem = current.problem) {
            is ApiResult.RateLimited -> problem.retryAt
            is ApiResult.Unavailable -> problem.retryAt
            else -> null
        }
        val nextPoll = lastAttemptAt?.plus(POLL_PERIOD) ?: now
        val next = listOfNotNull(nextPoll, retryAt).max()
        return Duration.between(now, next).toMillis().coerceAtLeast(0)
    }

    companion object {
        val POLL_PERIOD: Duration = Duration.ofSeconds(30)
        const val SCHEDULE_WINDOW_MIN = 120
        /** The API's longest window: a night bus shows up from early evening. */
        const val UPCOMING_WINDOW_MIN = 360
        val UPCOMING_MAX_AGE: Duration = Duration.ofMinutes(10)
        private val MADRID: ZoneId = ZoneId.of("Europe/Madrid")
    }
}
