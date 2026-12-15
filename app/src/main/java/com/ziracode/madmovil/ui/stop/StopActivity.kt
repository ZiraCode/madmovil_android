package com.ziracode.madmovil.ui.stop

import androidx.activity.enableEdgeToEdge
import android.Manifest
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import com.ziracode.madmovil.R
import com.ziracode.madmovil.alert.AlertSheet
import com.ziracode.madmovil.alert.ArrivalAlertService
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.databinding.ActivityStopBinding
import com.ziracode.madmovil.databinding.PanelListBinding
import com.ziracode.madmovil.domain.Accessibility
import com.ziracode.madmovil.domain.Fares
import com.ziracode.madmovil.ui.fares.FaresActivity
import com.ziracode.madmovil.domain.AlertTracker
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.LineColors
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopLines
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.TransportMode
import com.ziracode.madmovil.ui.common.ModeIcon
import com.ziracode.madmovil.domain.Recent
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.map.MapActivity
import com.ziracode.madmovil.ui.map.MapFragment
import com.ziracode.madmovil.ui.map.MapPaneHost
import com.ziracode.madmovil.ui.map.MapSupport
import com.ziracode.madmovil.widget.StopShortcuts
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Stop screen. Tabs: live arrivals, the timetable (CRTM only), the lines
 * (EMT: frequencies; CRTM: next pass) and walking transfers. Panels load on
 * first view. The line filter chips list every line of the stop, not only
 * those on the board, and filter both the arrivals and the timetable.
 */
class StopActivity : AppCompatActivity(), MapPaneHost {

    private lateinit var binding: ActivityStopBinding
    private val arrivalsAdapter = ArrivalsAdapter()
    private val departuresAdapter = DeparturesAdapter()
    private val linesAdapter = StopLinesAdapter { label ->
        startActivity(com.ziracode.madmovil.ui.line.LineActivity.intent(this, Network.EMT, label, null, null))
    }
    private val crtmLinesAdapter = CrtmStopLinesAdapter { line ->
        startActivity(com.ziracode.madmovil.ui.line.LineActivity.intent(this, line.network, line.label, line.routeId, line.name))
    }
    private val transfersAdapter = TransfersAdapter { nearby ->
        startActivity(intent(this, nearby.stop, nearby.name))
    }

    private val viewModel: StopViewModel by viewModels {
        val stop = StopRef.fromFavoriteId(requireNotNull(intent.getStringExtra(EXTRA_STOP_ID)))
        viewModelFactory { initializer { StopViewModel(appGraph.stops, stop, appGraph.lines) } }
    }

    private enum class Tab { ARRIVALS, TIMETABLE, LINES, TRANSFERS }

    private val tabs: List<Tab> by lazy {
        if (viewModel.stop is StopRef.Emt) {
            listOf(Tab.ARRIVALS, Tab.LINES, Tab.TRANSFERS)
        } else {
            listOf(Tab.ARRIVALS, Tab.TIMETABLE, Tab.LINES, Tab.TRANSFERS)
        }
    }

    /** Whether the user moved through the whole-day list (keep their place on reloads). */
    private var scrolledToUpcoming = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityStopBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setUpHeader()
        binding.backButton.setOnClickListener { finish() }
        binding.favoriteButton.setOnClickListener { toggleFavorite() }
        binding.moreButton.setOnClickListener { showMoreMenu() }
        ContextCompat.registerReceiver(this, pinnedReceiver, IntentFilter(ACTION_PINNED), ContextCompat.RECEIVER_NOT_EXPORTED)
        binding.boardRetryButton.setOnClickListener { viewModel.refreshNow() }
        binding.swipeRefresh.setOnRefreshListener { viewModel.refreshNow() }
        binding.arrivalsList.layoutManager = LinearLayoutManager(this)
        binding.arrivalsList.adapter = arrivalsAdapter
        binding.arrivalsList.itemAnimator = null
        arrivalsAdapter.stop = viewModel.stop
        arrivalsAdapter.onArrivalClick = ::showAlertSheet

        setUpPanel(binding.scheduleList, departuresAdapter) { viewModel.selectSchedule(viewModel.scheduleChoice, force = true) }
        if (viewModel.stop is StopRef.Emt) {
            setUpPanel(binding.linesPanel, linesAdapter) { viewModel.loadEmtInfo(force = true) }
        } else {
            setUpPanel(binding.linesPanel, crtmLinesAdapter) {
                viewModel.loadCrtmLines(force = true)
                viewModel.loadUpcoming(force = true)
            }
        }
        setUpPanel(binding.transfersPanel, transfersAdapter) { viewModel.loadConnections(force = true) }
        setUpScheduleRange()

        val stop = viewModel.stop
        binding.stopName.text = Display.place(intent.getStringExtra(EXTRA_STOP_NAME) ?: stop.code)
        // CRTM bus stops only learn their network from the board: a recent visit already knows it.
        networkHint = appGraph.recents.items.value
            .firstOrNull { it.isStop && it.id == stop.favoriteId }
            ?.networkOrUnknown?.takeIf { it != Network.UNKNOWN }
        renderHeader()

        setUpTabs()
        setUpMapPane()
        // A favourite opened here climbs the launcher's long-press list.
        if (savedInstanceState == null) appGraph.favorites.get(stop)?.let { StopShortcuts.opened(this, it) }
        if (savedInstanceState == null) rememberRecent(networkHint)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::render) }
                launch { viewModel.emtInfo.collect(::renderEmtInfo) }
                launch { viewModel.schedule.collect(::renderSchedule) }
                launch { viewModel.connections.collect(::renderConnections) }
                launch { viewModel.crtmLines.collect { renderCrtmLines() } }
                launch { viewModel.upcoming.collect { renderCrtmLines() } }
                launch { appGraph.lines.palette.collect(::applyPalette) }
                launch { appGraph.favorites.favorites.collect { renderFavorite() } }
                launch { appGraph.alerts.alerts.collect { arrivalsAdapter.alerts = it } }
                launch { appGraph.lines.ensureLoaded() }
                launch { appGraph.fares.sheet.collect { renderHeader() } }
                launch { appGraph.fares.ensureLoaded() }
                launch { viewModel.pollWhileVisible() }
                launch {
                    while (true) {
                        arrivalsAdapter.tick(Instant.now())
                        delay(TICK_MS)
                    }
                }
            }
        }
    }

    /**
     * A pin was asked for and not confirmed yet. Launchers differ (Pixel asks,
     * MIUI adds it quietly to another page and ignores repeats), so the button
     * always answers: already there, refused, or added once it really is.
     */
    private var pinPending = false

    private val pinnedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pinConfirmed()
    }

    private fun pinToHome() {
        val stop = viewModel.stop
        if (StopShortcuts.isPinned(this, stop)) {
            Snackbar.make(binding.root, R.string.pin_already, Snackbar.LENGTH_LONG).show()
            return
        }
        val callback = PendingIntent.getBroadcast(
            this, 0, Intent(ACTION_PINNED).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ).intentSender
        pinPending = StopShortcuts.pin(this, stop, binding.stopName.text?.toString().orEmpty(), callback)
        if (!pinPending) Snackbar.make(binding.root, R.string.pin_failed, Snackbar.LENGTH_LONG).show()
    }

    private fun pinConfirmed() {
        if (!pinPending) return
        pinPending = false
        Snackbar.make(binding.root, R.string.pin_added, Snackbar.LENGTH_LONG).show()
    }

    override fun onResume() {
        super.onResume()
        // Back from the launcher's own screen: some never send the callback.
        if (pinPending) {
            lifecycleScope.launch {
                delay(PIN_CHECK_MS)
                when {
                    StopShortcuts.isPinned(this@StopActivity, viewModel.stop) -> pinConfirmed()
                    // MIUI asks nothing: with its own "home screen shortcuts" permission
                    // off (the default, and again after each reinstall) it drops the pin.
                    pinPending && isMiui() -> {
                        pinPending = false
                        Snackbar.make(binding.root, R.string.pin_blocked_miui, Snackbar.LENGTH_LONG)
                            .setAction(R.string.alert_open_settings) { openMiuiPermissions() }
                            .show()
                    }
                }
            }
        }
    }

    private fun isMiui(): Boolean = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

    private fun openMiuiPermissions() {
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", packageName)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        try {
            startActivity(miui)
        } catch (_: ActivityNotFoundException) {
            startActivity(details)
        } catch (_: SecurityException) {
            startActivity(details)
        }
    }

    override fun onDestroy() {
        unregisterReceiver(pinnedReceiver)
        super.onDestroy()
    }

    /** Threshold waiting for the notification permission answer. */
    private var pendingAlert: Pair<Arrival, Int>? = null

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val (arrival, threshold) = pendingAlert ?: return@registerForActivityResult
        pendingAlert = null
        if (granted) startAlert(arrival, threshold) else notificationsOff()
    }

    private fun showAlertSheet(arrival: Arrival) {
        val store = appGraph.alerts
        AlertSheet.show(
            context = this,
            arrival = arrival,
            palette = arrivalsAdapter.palette,
            existing = arrivalsAdapter.alertFor(arrival),
            activeCount = store.active().size,
            lastThreshold = store.lastThreshold,
            onStart = { threshold -> requestAlert(arrival, threshold) },
            onCancel = { alert ->
                ArrivalAlertService.cancel(this, alert.id)
                Snackbar.make(binding.root, R.string.alert_canceled_snack, Snackbar.LENGTH_SHORT).show()
            },
        )
    }

    /** Notifications are asked for here, when the first alert is set (the sheet explains why). */
    private fun requestAlert(arrival: Arrival, threshold: Int) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        when {
            needsPermission -> {
                pendingAlert = arrival to threshold
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            !NotificationManagerCompat.from(this).areNotificationsEnabled() -> notificationsOff()
            else -> startAlert(arrival, threshold)
        }
    }

    private fun startAlert(arrival: Arrival, threshold: Int) {
        val store = appGraph.alerts
        if (store.isFull()) return
        val name = binding.stopName.text?.toString()?.takeIf { it.isNotBlank() }
        store.add(AlertTracker.start(store.nextId(), viewModel.stop, name, arrival, threshold, Instant.now()))
        ArrivalAlertService.sync(this)
        Snackbar.make(binding.root, R.string.alert_started, Snackbar.LENGTH_SHORT).show()
    }

    private fun notificationsOff() {
        Snackbar.make(binding.root, R.string.alert_notifications_off, Snackbar.LENGTH_LONG)
            .setAction(R.string.alert_open_settings) {
                // Android 7 has no public screen for one app's notifications: its app info instead.
                val settings = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                }
                try {
                    startActivity(settings)
                } catch (_: ActivityNotFoundException) {
                    // A trimmed-down system without that screen: the snackbar has said what to do.
                }
            }
            .show()
    }

    private fun setUpTabs() {
        tabs.forEach { tab ->
            binding.tabs.addTab(
                binding.tabs.newTab().setText(
                    when (tab) {
                        Tab.ARRIVALS -> R.string.tab_arrivals
                        Tab.TIMETABLE -> R.string.tab_timetable
                        Tab.LINES -> R.string.tab_lines
                        Tab.TRANSFERS -> R.string.tab_transfers
                    },
                ),
                false,
            )
        }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        binding.tabs.getTabAt(viewModel.selectedTab)?.select()
        showTab(viewModel.selectedTab)
        fitTabs()
    }

    /**
     * Equal tabs across the width when the widest label fits in its share;
     * otherwise (four tabs with large text) they scroll instead of wrapping.
     */
    private fun fitTabs() {
        val tabs = binding.tabs
        tabs.tabMode = TabLayout.MODE_SCROLLABLE
        tabs.tabGravity = TabLayout.GRAVITY_START
        tabs.post {
            val strip = tabs.getChildAt(0) as? android.view.ViewGroup ?: return@post
            val widest = (0 until strip.childCount).maxOfOrNull { strip.getChildAt(it).width } ?: return@post
            val available = tabs.width - tabs.paddingLeft - tabs.paddingRight
            if (widest * strip.childCount <= available) {
                tabs.tabMode = TabLayout.MODE_FIXED
                tabs.tabGravity = TabLayout.GRAVITY_FILL
            }
        }
    }

    private fun showTab(position: Int) {
        viewModel.selectedTab = position
        val tab = tabs[position]
        binding.arrivalsPanel.isVisible = tab == Tab.ARRIVALS
        binding.schedulePanel.isVisible = tab == Tab.TIMETABLE
        binding.linesPanel.root.isVisible = tab == Tab.LINES
        binding.transfersPanel.root.isVisible = tab == Tab.TRANSFERS
        renderLineFilter()
        when (tab) {
            Tab.ARRIVALS -> Unit
            Tab.TIMETABLE -> viewModel.selectSchedule(viewModel.scheduleChoice)
            Tab.LINES -> if (viewModel.stop is StopRef.Emt) {
                viewModel.loadEmtInfo()
            } else {
                viewModel.loadCrtmLines()
                viewModel.loadUpcoming()
            }
            Tab.TRANSFERS -> viewModel.loadConnections()
        }
    }

    private fun setUpPanel(panel: PanelListBinding, adapter: androidx.recyclerview.widget.RecyclerView.Adapter<*>, retry: () -> Unit) {
        panel.list.layoutManager = LinearLayoutManager(this)
        panel.list.adapter = adapter
        panel.list.itemAnimator = null
        panel.retryButton.setOnClickListener { retry() }
    }

    private fun setUpScheduleRange() {
        val ids = mapOf(
            ScheduleChoice.NEXT to R.id.rangeNext,
            ScheduleChoice.TODAY to R.id.rangeToday,
            ScheduleChoice.TOMORROW to R.id.rangeTomorrow,
        )
        binding.scheduleRange.check(ids.getValue(viewModel.scheduleChoice))
        binding.scheduleRange.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val choice = ids.entries.first { it.value == checkedId }.key
            if (choice != viewModel.scheduleChoice) scrolledToUpcoming = false
            viewModel.selectSchedule(choice)
        }
    }

    private fun applyPalette(palette: LinePalette) {
        arrivalsAdapter.palette = palette
        departuresAdapter.palette = palette
        linesAdapter.palette = palette
        crtmLinesAdapter.palette = palette
        transfersAdapter.palette = palette
    }

    /** The recent entry learns the real name and network once the board arrives. */
    private var recentUpdated = false

    private fun rememberRecent(network: Network?) {
        val stop = viewModel.stop
        val name = binding.stopName.text?.toString().orEmpty().ifEmpty { stop.code }
        appGraph.recents.add(Recent.stop(stop, name, ModeIcon.networkOf(stop, network)))
    }

    private fun render(state: StopUiState) {
        val board = state.board
        board?.stopName?.let { binding.stopName.text = Display.place(it) }
        if (board != null && !recentUpdated) {
            recentUpdated = true
            board.arrivals.firstOrNull()?.network?.takeIf { it != Network.UNKNOWN }?.let { networkHint = it }
            zone = board.zone
            municipality = board.municipality
            accessibility = board.accessibility
            accessibilityAsOf = board.accessibilityAsOf
            singleFares = board.singleFares
            rememberRecent(networkHint)
            renderHeader()
        }
        binding.boardProgress.isVisible = state.loading && board == null
        binding.swipeRefresh.isRefreshing = state.refreshing

        renderLineFilter()
        val filter = activeFilter()
        val arrivals = board?.arrivals.orEmpty().filter { filter == null || it.line == filter }
        arrivalsAdapter.submitList(arrivals)
        binding.emptyText.isVisible = board != null && arrivals.isEmpty()
        binding.emptyText.text = if (filter != null) emptyLineText(filter) else getString(R.string.board_empty)
        // The timetable follows the same chip.
        if (filter != renderedScheduleFilter) renderSchedule(viewModel.schedule.value)

        val notice = when {
            board == null -> null
            board.noScheduleData -> getString(R.string.no_schedule_data)
            !board.realtimeAvailable -> getString(R.string.realtime_unavailable)
            else -> null
        }
        binding.boardNoticeCard.isVisible = notice != null
        binding.boardNoticeText.text = notice

        renderStrip(state)

        binding.attributionText.isVisible = board?.attribution != null
        binding.attributionText.text = board?.attribution
    }

    /** Every line of the stop: its own list (EMT detail, CRTM search) plus the board's. */
    private fun stopLines(): List<String> {
        val own = when (viewModel.stop) {
            is StopRef.Emt -> viewModel.emtInfo.value.data?.lines.orEmpty().map { it.label }
            is StopRef.Crtm -> viewModel.crtmLines.value.data.orEmpty().map { it.label }
        }
        return StopLines.union(own, viewModel.state.value.board?.arrivals.orEmpty().map { it.line })
    }

    /** The chosen line, if the stop still has it. */
    private fun activeFilter(): String? = viewModel.state.value.lineFilter?.takeIf { it in filterLines }

    /**
     * A line with nothing on the board: say when it passes next (CRTM, from
     * the timetable of the next hours), so a night bus does not look absent.
     */
    private fun emptyLineText(line: String): String {
        val base = getString(R.string.board_empty_line, line)
        if (viewModel.stop !is StopRef.Crtm) return base
        viewModel.loadUpcoming()
        val upcoming = viewModel.upcoming.value.data ?: return base
        val next = StopLines.nextByLine(upcoming.departures, Instant.now())[line]
        val extra = when {
            next != null -> getString(R.string.board_next_pass, Display.clock(next.departureAt))
            upcoming.noScheduleData -> null
            else -> getString(R.string.line_no_pass_hours, (upcoming.windowMin ?: StopViewModel.UPCOMING_WINDOW_MIN) / 60)
        }
        return if (extra != null) "$base\n$extra" else base
    }

    /** One chip per line of the stop plus "All"; rebuilt only when the lines change. */
    private var filterLines: List<String> = emptyList()

    private fun renderLineFilter() {
        val sorted = stopLines()
        val tab = tabs.getOrNull(viewModel.selectedTab)
        binding.lineFilterScroll.isVisible = sorted.size > 1 && (tab == Tab.ARRIVALS || tab == Tab.TIMETABLE)
        if (sorted.size <= 1) {
            filterLines = sorted
            return
        }
        val selected = viewModel.state.value.lineFilter
        if (sorted != filterLines) {
            filterLines = sorted
            val group = binding.lineFilter
            group.setOnCheckedStateChangeListener(null)
            group.removeAllViews()
            group.addView(filterChip(getString(R.string.filter_all_lines), null, ALL_CHIP_ID))
            sorted.forEachIndexed { i, line -> group.addView(filterChip(line, getString(R.string.filter_line_a11y, line), i + 1)) }
            group.setOnCheckedStateChangeListener { _, ids ->
                val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
                viewModel.filterLine(if (id == ALL_CHIP_ID) null else filterLines.getOrNull(id - 1))
            }
        }
        val checkedId = selected?.let { filterLines.indexOf(it) }?.takeIf { it >= 0 }?.plus(1) ?: ALL_CHIP_ID
        if (binding.lineFilter.checkedChipId != checkedId) binding.lineFilter.check(checkedId)
    }

    private fun filterChip(text: String, description: String?, chipId: Int) =
        com.google.android.material.chip.Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
            id = chipId
            this.text = text
            isCheckable = true
            isCheckedIconVisible = true
            contentDescription = description
        }

    private fun renderFavorite() {
        val saved = appGraph.favorites.isFavorite(viewModel.stop)
        val label = getString(if (saved) R.string.favorite_remove else R.string.favorite_add)
        // Shape changes with the state (plus / tick), not only the colour.
        val button = binding.favoriteButton as com.google.android.material.button.MaterialButton
        button.setIconResource(if (saved) R.drawable.ic_star_filled else R.drawable.ic_star)
        // On the band, the star takes the band's ink: filled or outlined says the state.
        button.iconTint = android.content.res.ColorStateList.valueOf(headerInk)
        binding.favoriteButton.contentDescription = label
        androidx.appcompat.widget.TooltipCompat.setTooltipText(binding.favoriteButton, label)
    }

    private fun toggleFavorite() {
        val store = appGraph.favorites
        val stop = viewModel.stop
        if (store.isFavorite(stop)) {
            val before = store.favorites.value
            store.remove(stop)
            com.google.android.material.snackbar.Snackbar.make(binding.root, R.string.favorite_removed, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction(R.string.undo) { store.replaceAll(before) }
                .show()
        } else {
            store.add(stop, binding.stopName.text.toString())
            com.google.android.material.snackbar.Snackbar.make(binding.root, R.string.favorite_added, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction(R.string.edit) {
                    store.get(stop)?.let { fav ->
                        com.ziracode.madmovil.ui.home.FavoriteEditSheet.show(
                            this,
                            store,
                            fav,
                            stopLines(),
                        ) {}
                    }
                }
                .show()
        }
    }

    private fun share() {
        val stop = viewModel.stop
        val url = when (stop) {
            is StopRef.Emt -> "$WEB_URL/parada/${stop.code}"
            is StopRef.Crtm -> "$WEB_URL/parada/crtm/${stop.code}"
        }
        val text = getString(R.string.share_stop_text, binding.stopName.text, stop.code, url)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, getString(R.string.share_stop)))
    }

    private fun renderEmtInfo(panel: PanelState<com.ziracode.madmovil.domain.EmtStopInfo>) {
        val info = panel.data
        if (info != null) {
            binding.stopName.text = Display.place(info.name)
            emtAddress = info.address?.trim()?.ifEmpty { null }
            renderHeader()
            linesAdapter.submit(info.lines)
            render(viewModel.state.value)
        }
        renderPanel(binding.linesPanel, panel, isEmpty = info != null && info.lines.isEmpty(), emptyText = R.string.lines_empty)
    }

    /** CRTM Lines tab: the stop's lines with their next pass, once the timetable of the next hours is in. */
    private fun renderCrtmLines() {
        if (viewModel.stop !is StopRef.Crtm) return
        val panel = viewModel.crtmLines.value
        val lines = panel.data
        val upcoming = viewModel.upcoming.value
        if (lines != null) {
            val schedule = upcoming.data
            crtmLinesAdapter.submit(
                lines,
                schedule?.let { StopLines.nextByLine(it.departures, Instant.now()) }.orEmpty(),
                schedule?.takeIf { !it.noScheduleData }?.let { (it.windowMin ?: StopViewModel.UPCOMING_WINDOW_MIN) / 60 },
            )
        }
        renderPanel(binding.linesPanel, panel, isEmpty = lines != null && lines.isEmpty(), emptyText = R.string.lines_empty)
        // New lines or a new next pass change the chips and the empty board text.
        render(viewModel.state.value)
    }

    /** Line filter the timetable list was last drawn with. */
    private var renderedScheduleFilter: String? = null

    private fun renderSchedule(panel: PanelState<com.ziracode.madmovil.domain.StopSchedule>) {
        val schedule = panel.data
        val now = Instant.now()
        val filter = activeFilter()
        if (filter != renderedScheduleFilter) scrolledToUpcoming = false
        renderedScheduleFilter = filter
        val departures = schedule?.departures.orEmpty().filter { filter == null || it.line == filter }
        departuresAdapter.submit(departures, now)
        val notice = when {
            schedule == null -> null
            schedule.noScheduleData -> getString(R.string.schedule_no_timetables)
            schedule.calendarFallback -> getString(R.string.schedule_calendar_fallback)
            else -> null
        }
        binding.scheduleList.noticeCard.isVisible = notice != null
        binding.scheduleList.noticeText.text = notice
        renderPanel(
            binding.scheduleList,
            panel,
            isEmpty = schedule != null && departures.isEmpty() && !schedule.noScheduleData,
            emptyText = R.string.schedule_empty,
            emptyMessage = filter?.let { getString(R.string.schedule_empty_line, it) },
        )
        if (schedule != null && schedule.windowMin == null && !scrolledToUpcoming) {
            scrolledToUpcoming = true
            (binding.scheduleList.list.layoutManager as LinearLayoutManager)
                .scrollToPositionWithOffset(departuresAdapter.firstUpcoming(), 0)
        } else if (schedule != null && schedule.windowMin != null) {
            binding.scheduleList.list.scrollToPosition(0)
        }
    }

    private fun renderConnections(panel: PanelState<com.ziracode.madmovil.domain.StopConnections>) {
        val data = panel.data
        if (data != null) {
            transfersAdapter.submit(data.stops, getString(R.string.transfers_stops_heading))
        }
        binding.transfersPanel.noticeCard.isVisible = data?.degraded == true
        binding.transfersPanel.noticeText.text = getString(R.string.transfers_degraded)
        renderPanel(
            binding.transfersPanel,
            panel,
            isEmpty = data != null && data.stops.isEmpty(),
            emptyText = R.string.transfers_empty,
        )
    }

    /** Progress, empty and problem states shared by the three panels. */
    private fun renderPanel(
        panel: PanelListBinding,
        state: PanelState<*>,
        isEmpty: Boolean,
        emptyText: Int,
        emptyMessage: String? = null,
    ) {
        panel.progress.isVisible = state.loading && state.data == null
        val problem = state.problem?.let(::problemText)
        val message = when {
            state.loading && state.data == null -> null
            problem != null && state.data == null -> problem
            isEmpty -> emptyMessage ?: getString(emptyText)
            else -> null
        }
        panel.messageBox.isVisible = message != null
        panel.messageText.text = message
        panel.retryButton.isVisible = problem != null && state.data == null && state.problem !is ApiResult.RateLimited
        panel.list.isVisible = message == null
    }

    /**
     * One neutral line under the tabs when something is wrong: what happened
     * and how old the data on screen is. Red only for a stop that is gone.
     */
    private fun renderStrip(state: StopUiState) {
        val problem = state.problem
        binding.problemCard.isVisible = problem != null
        if (problem == null) return
        val since = state.updatedAt?.takeIf { state.board != null }?.let(Display::clock)
        binding.problemText.text = when {
            problem == ApiResult.Offline && since != null -> getString(R.string.strip_offline, since)
            problem is ApiResult.ServerError || problem is ApiResult.BadResponse ->
                if (since != null) getString(R.string.strip_stale, since) else getString(R.string.no_data)
            else -> problemText(problem)
        }
        val gone = problem is ApiResult.NotFound
        val (bg, fg) = if (gone) {
            com.google.android.material.R.attr.colorErrorContainer to com.google.android.material.R.attr.colorOnErrorContainer
        } else {
            com.google.android.material.R.attr.colorSurfaceContainerHighest to com.google.android.material.R.attr.colorOnSurfaceVariant
        }
        val fgColor = com.google.android.material.color.MaterialColors.getColor(binding.problemCard, fg)
        binding.problemCard.setCardBackgroundColor(com.google.android.material.color.MaterialColors.getColor(binding.problemCard, bg))
        binding.problemText.setTextColor(fgColor)
        binding.problemIcon.imageTintList = android.content.res.ColorStateList.valueOf(fgColor)
        binding.boardRetryButton.isVisible = problem !is ApiResult.RateLimited && !gone
    }

    /** Network of the stop as far as we know it (CRTM bus stops: from a recent visit or the board). */
    private var networkHint: Network? = null
    private var zone: String? = null
    private var municipality: String? = null
    private var emtAddress: String? = null
    private var accessibility: Accessibility? = null
    private var accessibilityAsOf: java.time.LocalDate? = null
    /** Ids of the single tickets of the stop, from its board (CRTM). */
    private var singleFares: List<String> = emptyList()
    /** Single ticket shown in the header; null = no prices or no data for the stop. */
    private var stopFare: com.ziracode.madmovil.domain.StopFare? = null

    /** Short screens: one header row, the accessibility grade and the price join the subtitle. */
    private var compactHeader = false

    /** Text and icon colour on the header band. */
    private var headerInk: Int = 0

    /**
     * The band runs under the status bar; the rest of the screen keeps clear of
     * the system bars. On short screens (a phone on its side) the badge and the
     * name join the button row so the board keeps its room.
     */
    private fun setUpHeader() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
            binding.headerBand.updatePadding(top = bars.top)
            insets
        }
        binding.accessibilityButton.setOnClickListener { showAccessibility() }
        binding.fareButton.setOnClickListener { openFares() }
        compactHeader = resources.configuration.screenHeightDp < COMPACT_HEADER_HEIGHT_DP
        if (compactHeader) {
            val identity = binding.headerIdentity
            binding.headerBand.removeView(identity)
            binding.headerButtons.removeView(binding.headerSpacer)
            identity.updatePadding(left = dp(4), right = dp(8))
            binding.headerButtons.addView(
                identity,
                1,
                android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            binding.headerBand.updatePadding(bottom = dp(4))
            binding.stopBadge.layoutParams = binding.stopBadge.layoutParams.apply {
                width = dp(40)
                height = dp(40)
            }
            binding.stopName.maxLines = 1
            // The subtitle goes under the name; grade and price join it (see subtitle()).
            binding.headerDetails.removeView(binding.stopSubtitle)
            binding.headerTexts.addView(
                binding.stopSubtitle,
                android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2) },
            )
            binding.headerDetails.isVisible = false
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /**
     * Band in the network's tone with our own badge: a letter for stations
     * (M, ML, C, as on the map) or the bus glyph. Colour is never alone: the
     * badge and the subtitle name the network. Unknown network (a CRTM bus stop
     * before its board arrives): neutral band.
     */
    private fun renderHeader() {
        val stop = viewModel.stop
        val network = ModeIcon.networkOf(stop, networkHint)
        val known = network != Network.UNKNOWN
        val band: Int
        if (known) {
            val colors = LineColors.accessible(LineColors.network(network))
            band = colors.background or OPAQUE
            headerInk = colors.text or OPAQUE
        } else {
            band = com.google.android.material.color.MaterialColors.getColor(
                binding.headerBand, com.google.android.material.R.attr.colorSurfaceContainerHigh,
            )
            headerInk = com.google.android.material.color.MaterialColors.getColor(
                binding.headerBand, com.google.android.material.R.attr.colorOnSurface,
            )
        }
        binding.headerBand.setBackgroundColor(band)
        // White ink means a dark band: light status bar icons, and the other way round.
        WindowCompat.getInsetsController(window, binding.root).isAppearanceLightStatusBars =
            (headerInk and 0xFFFFFF) != LineColors.WHITE
        val inkList = android.content.res.ColorStateList.valueOf(headerInk)
        binding.stopName.setTextColor(headerInk)
        binding.stopSubtitle.setTextColor(headerInk)
        binding.accessibilityButton.setTextColor(headerInk)
        binding.fareButton.setTextColor(headerInk)
        listOf(binding.backButton, binding.moreButton, binding.accessibilityButton, binding.fareButton).forEach {
            (it as com.google.android.material.button.MaterialButton).iconTint = inkList
        }
        renderFavorite()

        // On the white tile: the band itself when it carries white text (≥ 4.5:1 on white), else the ink.
        val glyph = if (known && (headerInk and 0xFFFFFF) == LineColors.WHITE) band else headerInk
        val letter = ModeIcon.letter(network)
        binding.stopBadgeText.isVisible = letter != null
        binding.stopBadgeIcon.isVisible = letter == null
        binding.stopBadgeText.text = letter
        binding.stopBadgeText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, if ((letter?.length ?: 0) > 1) 19f else 24f)
        binding.stopBadgeText.setTextColor(glyph)
        binding.stopBadgeIcon.setImageResource(ModeIcon.icon(network))
        binding.stopBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(glyph)

        stopFare = appGraph.fares.sheet.value
            ?.let { Fares.forStop(it.effectiveOn(Display.madridToday()), network, singleFares) }
        binding.stopSubtitle.text = subtitle(stop, network)
        val fareLabel = stopFare?.let { Display.stopFare(this, it) }
        binding.fareButton.isVisible = fareLabel != null && !compactHeader
        binding.fareButton.text = fareLabel
        val grade = accessibilityLabel(network)
        binding.accessibilityButton.isVisible = grade != null && !compactHeader
        binding.accessibilityButton.text = grade
        binding.accessibilityButton.setIconResource(
            if (accessibility == Accessibility.NONE) R.drawable.ic_not_accessible else R.drawable.ic_accessible,
        )
        binding.headerFacts.isVisible = binding.accessibilityButton.isVisible || binding.fareButton.isVisible
    }

    /** "Accessible", "Partly accessible", "Not accessible" ("Stop not adapted" for bus stops). */
    private fun accessibilityLabel(network: Network): String? {
        val bus = TransportMode.of(network) == TransportMode.BUS
        return when (accessibility ?: return null) {
            Accessibility.TOTAL -> getString(R.string.accessibility_total)
            Accessibility.PARTIAL -> getString(R.string.accessibility_partial)
            Accessibility.NONE -> getString(if (bus) R.string.accessibility_none_stop else R.string.accessibility_none)
        }
    }

    /** What the grade means, that it covers the stop and not the buses, and how old the survey is. */
    private fun showAccessibility() {
        val grade = accessibility ?: return
        val network = ModeIcon.networkOf(viewModel.stop, networkHint)
        val bus = TransportMode.of(network) == TransportMode.BUS
        val meaning = getString(
            when (grade) {
                Accessibility.TOTAL -> if (bus) R.string.accessibility_total_stop else R.string.accessibility_total_station
                Accessibility.PARTIAL -> if (bus) R.string.accessibility_partial_stop else R.string.accessibility_partial_station
                Accessibility.NONE -> if (bus) R.string.accessibility_none_stop_info else R.string.accessibility_none_station_info
            },
        )
        val parts = mutableListOf(meaning)
        if (bus) parts += getString(R.string.accessibility_stop_not_buses)
        parts += accessibilityAsOf?.let { getString(R.string.accessibility_as_of, Display.month(this, it)) }
            ?: getString(R.string.accessibility_no_date)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(accessibilityLabel(network))
            .setMessage(parts.joinToString("\n\n"))
            .setPositiveButton(R.string.close, null)
            .show()
    }

    /** "Interurban buses · Stop 08765 · Zone B1": network (and town for urban buses), number on the pole, zone. */
    private fun subtitle(stop: StopRef, network: Network): String {
        val name = Display.networkNameOrCrtm(this, network)
        val parts = mutableListOf(
            municipality?.takeIf { network == Network.URBAN }
                ?.let { getString(R.string.network_in_town, name, Display.place(it)) }
                ?: name,
        )
        emtAddress?.let { parts += it }
        if (TransportMode.of(network) == TransportMode.BUS) parts += getString(R.string.stop_number, stop.code)
        zone?.let { parts += getString(R.string.fare_zone, it) }
        if (compactHeader) accessibilityLabel(network)?.let { parts += it }
        // Non-breaking spaces: the price never splits from its label.
        if (compactHeader) stopFare?.let { parts += Display.stopFare(this, it).replace(' ', '\u00A0') }
        return parts.joinToString(" · ")
    }

    /** Prices screen, at this stop's network with its tickets marked. */
    private fun openFares() {
        val fare = stopFare ?: return
        val network = ModeIcon.networkOf(viewModel.stop, networkHint)
        // Cercanías: the whole table applies, marking every row would say nothing.
        val marked = if (network == Network.CERCANIAS) emptyList() else fare.productIds
        startActivity(FaresActivity.intent(this, network, marked))
    }

    /** Wide tablets: the stop's map beside the tabs, drawn from this screen's board (no second poll). */
    private val twoPane: Boolean by lazy { resources.getBoolean(R.bool.two_pane) && MapSupport.isAvailable(this) }

    private fun setUpMapPane() {
        binding.mapPane.isVisible = twoPane
        val current = supportFragmentManager.findFragmentById(R.id.mapPane)
        when {
            twoPane && current == null -> {
                val args = MapActivity.stopIntent(this, viewModel.stop, binding.stopName.text?.toString()).extras ?: Bundle()
                supportFragmentManager.beginTransaction()
                    .replace(R.id.mapPane, MapFragment.newInstance(args, MapFragment.Host.PANE))
                    .commit()
            }
            // Turned to a narrower shape: the restored pane goes.
            !twoPane && current != null -> supportFragmentManager.beginTransaction().remove(current).commit()
        }
    }

    override fun paneBoards(): Flow<Board?> = viewModel.state.map { it.board }.distinctUntilChanged()

    private fun showMoreMenu() {
        val popup = androidx.appcompat.widget.PopupMenu(this, binding.moreButton)
        popup.inflate(R.menu.stop_more)
        popup.menu.findItem(R.id.action_map).isVisible = MapSupport.isAvailable(this) && !twoPane
        popup.menu.findItem(R.id.action_pin).isVisible = StopShortcuts.canPin(this)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_map ->
                    startActivity(MapActivity.stopIntent(this, viewModel.stop, binding.stopName.text?.toString()))
                R.id.action_share -> share()
                R.id.action_pin -> pinToHome()
            }
            true
        }
        popup.show()
    }

    private fun problemText(problem: ApiResult.Failure): String = when (problem) {
        ApiResult.Offline -> getString(R.string.problem_offline)
        is ApiResult.RateLimited -> getString(R.string.problem_rate_limited, Display.clock(problem.retryAt))
        is ApiResult.Unavailable -> getString(R.string.problem_unavailable, Display.clock(problem.retryAt))
        is ApiResult.NotFound -> getString(R.string.problem_not_found)
        is ApiResult.ServerError -> getString(R.string.problem_server)
        is ApiResult.BadResponse -> getString(R.string.problem_bad_response)
    }

    companion object {
        private const val EXTRA_STOP_ID = "stop_id"
        private const val EXTRA_STOP_NAME = "stop_name"
        private const val WEB_URL = "https://madmovil.es"
        private const val ALL_CHIP_ID = 1_000
        private const val OPAQUE = 0xFF shl 24

        /** Below this height the header takes a single row. */
        private const val COMPACT_HEADER_HEIGHT_DP = 480

        /** Repaint of the time left: minutes granularity, so every 5 s is plenty. */
        private const val TICK_MS = 5_000L
        /** Sent by the system through our own PendingIntent once a pin is on the home screen. */
        private const val ACTION_PINNED = "com.ziracode.madmovil.action.STOP_PINNED"
        /** Launchers write the new item just after handing back control. */
        private const val PIN_CHECK_MS = 700L

        fun intent(context: Context, stop: StopRef, name: String?): Intent =
            Intent(context, StopActivity::class.java)
                .putExtra(EXTRA_STOP_ID, stop.favoriteId)
                .putExtra(EXTRA_STOP_NAME, name)
    }
}
