package com.ziracode.madmovil.ui.line

import androidx.activity.enableEdgeToEdge
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.LinearLayoutManager
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.databinding.ActivityLineBinding
import com.ziracode.madmovil.domain.DayType
import com.ziracode.madmovil.domain.Frequencies
import com.ziracode.madmovil.domain.FrequencyPattern
import com.ziracode.madmovil.domain.LineColors
import com.ziracode.madmovil.domain.LineInfo
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Recent
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.ServiceSpan
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.line.LineAdapter.Row
import com.ziracode.madmovil.ui.map.MapActivity
import com.ziracode.madmovil.ui.map.MapFragment
import com.ziracode.madmovil.ui.map.MapPaneHost
import com.ziracode.madmovil.ui.map.MapSupport
import com.ziracode.madmovil.ui.stop.StopActivity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Line screen: direction switch, notices, service hours and the stops of
 * the chosen direction (tap opens the stop). The map button shows the
 * drawn route of that direction.
 */
class LineActivity : AppCompatActivity(), MapPaneHost {

    private lateinit var binding: ActivityLineBinding

    private val viewModel: LineViewModel by viewModels {
        val network = Network.valueOf(requireNotNull(intent.getStringExtra(EXTRA_NETWORK)))
        val label = requireNotNull(intent.getStringExtra(EXTRA_LABEL))
        val routeId = intent.getStringExtra(EXTRA_ROUTE_ID)
        viewModelFactory { initializer { LineViewModel(appGraph.linesRepository, network, label, routeId) } }
    }

    private val adapter = LineAdapter(
        onStop = { startActivity(StopActivity.intent(this, it.stop, it.name)) },
        onLink = ::openLink,
        onToggle = { viewModel.toggleIncidents() },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityLineBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.backButton.setOnClickListener { finish() }
        binding.moreButton.setOnClickListener {
            val popup = androidx.appcompat.widget.PopupMenu(this, binding.moreButton)
            popup.inflate(R.menu.line_more)
            popup.setOnMenuItemClickListener { share(); true }
            popup.show()
        }
        binding.mapButton.setOnClickListener {
            startActivity(
                MapActivity.routeIntent(this, viewModel.network, viewModel.label, viewModel.routeId, viewModel.state.value.direction),
            )
        }
        binding.content.list.layoutManager = LinearLayoutManager(this)
        binding.content.list.adapter = adapter
        binding.content.list.itemAnimator = null
        binding.content.retryButton.setOnClickListener { viewModel.load() }
        binding.directions.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val index = if (checkedId == R.id.direction1) 1 else 0
            if (index != viewModel.state.value.direction) {
                viewModel.selectDirection(index)
                binding.content.list.scrollToPosition(0)
            }
        }

        binding.lineName.text = Display.place(intent.getStringExtra(EXTRA_NAME) ?: "")
        binding.lineSubtitle.text = Display.networkNameOrCrtm(this, viewModel.network)
        paintHeader(LinePalette.EMPTY)
        setUpMapPane()
        if (savedInstanceState == null) {
            appGraph.recents.add(
                Recent.line(viewModel.network, viewModel.label, viewModel.routeId, intent.getStringExtra(EXTRA_NAME)),
            )
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { appGraph.lines.ensureLoaded() }
                launch {
                    combine(viewModel.state, appGraph.lines.palette) { state, palette -> state to palette }
                        .collect { (state, palette) -> render(state, palette) }
                }
            }
        }
    }

    /** Wide tablets: the route map beside the stops, drawn from this screen's line (no second request). */
    private val twoPane: Boolean by lazy { resources.getBoolean(R.bool.two_pane) && MapSupport.isAvailable(this) }

    private fun setUpMapPane() {
        binding.mapPane.isVisible = twoPane
        val current = supportFragmentManager.findFragmentById(R.id.mapPane)
        when {
            twoPane && current == null -> {
                val args = MapActivity.routeIntent(this, viewModel.network, viewModel.label, viewModel.routeId, viewModel.state.value.direction)
                    .extras ?: Bundle()
                supportFragmentManager.beginTransaction()
                    .replace(R.id.mapPane, MapFragment.newInstance(args, MapFragment.Host.PANE))
                    .commit()
            }
            // Turned to a narrower shape: the restored pane goes.
            !twoPane && current != null -> supportFragmentManager.beginTransaction().remove(current).commit()
        }
    }

    override fun paneRoute(): Flow<Pair<LineInfo, Int>?> =
        viewModel.state.map { s -> s.line?.let { it to s.direction } }.distinctUntilChanged()

    private fun paintHeader(palette: LinePalette) {
        Display.paintLineChip(binding.lineChip, viewModel.label, viewModel.network, palette)
        adapter.lineColor = LineColors.chip(viewModel.label, viewModel.network, palette).background or (0xFF shl 24)
    }

    private fun render(state: LineUiState, palette: LinePalette) {
        paintHeader(palette)
        val line = state.line
        val panel = binding.content
        panel.progress.isVisible = state.loading && line == null
        val problem = state.problem?.let { Display.problemText(this, it) }
        panel.messageBox.isVisible = line == null && problem != null
        panel.messageText.text = problem
        panel.retryButton.isVisible = state.problem !is ApiResult.RateLimited
        panel.noticeCard.isVisible = false
        panel.list.isVisible = line != null
        // The map needs something to draw: a route or stops with a position.
        val drawable = line?.directions?.any { d -> d.path.isNotEmpty() || d.stops.any { it.position != null } } == true
        binding.mapButton.isVisible = MapSupport.isAvailable(this) && drawable && !twoPane
        // The pane waits for the line; without anything to draw the stops take the whole width.
        if (twoPane) binding.mapPane.isVisible = line == null || drawable
        if (line == null) {
            binding.directions.isVisible = false
            return
        }

        binding.lineName.text = Display.place(line.name)
        val direction = line.directions.getOrNull(state.direction) ?: line.directions.firstOrNull()
        binding.lineSubtitle.text = direction
            ?.let {
                resources.getQuantityString(
                    R.plurals.line_stop_count,
                    it.stops.size,
                    Display.networkNameOrCrtm(this, line.network),
                    it.stops.size,
                )
            }
            ?: Display.networkNameOrCrtm(this, line.network)
        renderDirections(line, state.direction)
        adapter.submit(rows(line, state.direction, state.incidentsExpanded))
    }

    private fun renderDirections(line: LineInfo, selected: Int) {
        val dirs = line.directions
        binding.directions.isVisible = dirs.size > 1
        if (dirs.size < 2) return
        binding.direction0.text = getString(R.string.towards, Display.place(dirs[0].headsign))
        binding.direction1.text = getString(R.string.towards, Display.place(dirs[1].headsign))
        val id = if (selected == 1) R.id.direction1 else R.id.direction0
        if (binding.directions.checkedButtonId != id) binding.directions.check(id)
    }

    private fun rows(line: LineInfo, selected: Int, incidentsExpanded: Boolean): List<Row> = buildList {
        val direction = line.directions.getOrNull(selected) ?: line.directions.firstOrNull()

        if (line.incidents.isNotEmpty()) {
            add(Row.Collapsible(getString(R.string.line_incidents), line.incidents.size, incidentsExpanded))
        }
        if (line.incidents.isNotEmpty() && incidentsExpanded) {
            line.incidents.forEach { incident ->
                val dates = if (incident.startsAt != null && incident.endsAt != null) {
                    getString(R.string.line_incident_dates, DATE.format(incident.startsAt), DATE.format(incident.endsAt))
                } else {
                    null
                }
                add(
                    Row.Info(
                        title = incident.title,
                        body = listOfNotNull(dates, incident.description.ifBlank { null }).joinToString("\n\n"),
                        link = incident.url,
                        linkText = getString(R.string.open_document),
                    ),
                )
            }
            line.attribution?.let { add(Row.Info(null, it)) }
        }

        add(Row.Title(getString(R.string.line_hours)))
        val spans = direction?.spans.orEmpty()
        when {
            line.noSchedule -> add(Row.Info(null, getString(R.string.line_no_schedule)))
            spans.isNotEmpty() -> add(Row.Info(null, spans.joinToString("\n") { spanText(it) }))
            else -> add(Row.Info(null, getString(R.string.line_no_schedule)))
        }
        // Approximate headways go under "no timetables", never in its place.
        val frequencies = direction?.frequencies.orEmpty()
        if (frequencies.isNotEmpty()) {
            val source = line.frequencyFeed?.let(::feedMonth)
            add(
                Row.Info(
                    getString(R.string.line_freq_title),
                    if (source != null) getString(R.string.line_freq_note, source) else getString(R.string.line_freq_note_undated),
                ),
            )
            frequencies.forEach { add(Row.Info(daysText(it.days), bandsText(it))) }
        }

        if (direction != null) {
            add(Row.Title(getString(R.string.line_stops)))
            direction.stops.forEachIndexed { i, stop ->
                add(Row.Stop(stop, i + 1, i == 0, i == direction.stops.lastIndex))
            }
        }
    }

    private fun spanText(span: ServiceSpan): String {
        val first = span.first ?: "?"
        val last = span.last ?: "?"
        val frequency = when {
            span.minFreqMin != null && span.maxFreqMin != null && span.minFreqMin != span.maxFreqMin ->
                getString(R.string.frequency_range, minOf(span.minFreqMin, span.maxFreqMin), maxOf(span.minFreqMin, span.maxFreqMin))
            span.minFreqMin != null || span.maxFreqMin != null ->
                getString(R.string.frequency_every, span.minFreqMin ?: span.maxFreqMin)
            else -> null
        }
        val day = when (span.dayType) {
            DayType.WEEKDAY -> getString(R.string.day_weekday_title)
            DayType.SATURDAY -> getString(R.string.day_saturday_title)
            DayType.HOLIDAY -> getString(R.string.day_holiday_title)
            DayType.UNKNOWN -> null
        }
        val base = if (day != null) {
            getString(R.string.line_span, day, first, last)
        } else {
            getString(R.string.line_span_today, first, last)
        }
        return listOfNotNull(base, frequency).joinToString(" · ")
    }

    /** "06:05–07:00 · every 9 min", one band per line. */
    private fun bandsText(pattern: FrequencyPattern): String = pattern.bands.joinToString("\n") {
        getString(R.string.line_freq_band, Frequencies.clock(it.fromMin), Frequencies.clock(it.toMin), it.headwayMin)
    }

    /** [0,1,2,3] → "Monday to Thursday"; [5,6] → "Saturday and Sunday". */
    private fun daysText(days: List<Int>): String {
        val names = resources.getStringArray(R.array.day_names)
        val text = Frequencies.dayRuns(days).joinToString(", ") { run ->
            when (run.last - run.first) {
                0 -> names[run.first]
                1 -> getString(R.string.days_pair, names[run.first], names[run.last])
                else -> getString(R.string.days_range, names[run.first], names[run.last])
            }
        }
        return text.replaceFirstChar { it.titlecase(currentLocale()) }
    }

    /** Feed version "20250527" → "May 2025" / "mayo de 2025"; null if it is not a date. */
    private fun feedMonth(version: String): String? {
        val date = try {
            java.time.LocalDate.parse(version, DateTimeFormatter.BASIC_ISO_DATE)
        } catch (_: java.time.format.DateTimeParseException) {
            return null
        }
        return Display.month(this, date)
    }

    private fun currentLocale(): java.util.Locale =
        androidx.core.os.ConfigurationCompat.getLocales(resources.configuration)[0] ?: java.util.Locale.getDefault()

    private fun share() {
        val url = if (viewModel.network == Network.EMT || viewModel.routeId == null) {
            "$WEB_URL/linea/${Uri.encode(viewModel.label)}"
        } else {
            "$WEB_URL/linea/crtm/${Uri.encode(viewModel.routeId)}"
        }
        val name = viewModel.state.value.line?.name ?: binding.lineName.text
        val text = getString(R.string.share_line_text, viewModel.label, name, url)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, getString(R.string.share_line)))
    }

    /** Incident documents open in the user's browser, not inside the app. */
    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            // No browser: nothing to do.
        }
    }

    companion object {
        private const val EXTRA_NETWORK = "network"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_ROUTE_ID = "route_id"
        private const val EXTRA_NAME = "name"
        private const val WEB_URL = "https://madmovil.es"
        private val DATE = DateTimeFormatter.ofPattern("d/M/yyyy").withZone(ZoneId.of("Europe/Madrid"))

        /** EMT lines go by [label]; CRTM lines need their exact [routeId]. */
        fun intent(context: Context, network: Network, label: String, routeId: String?, name: String?): Intent =
            Intent(context, LineActivity::class.java)
                .putExtra(EXTRA_NETWORK, network.name)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_ROUTE_ID, routeId)
                .putExtra(EXTRA_NAME, name)
    }
}
