package com.ziracode.madmovil.ui.stop

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.ziracode.madmovil.R
import com.ziracode.madmovil.databinding.ItemDepartureBinding
import com.ziracode.madmovil.databinding.ItemNearbyStopBinding
import com.ziracode.madmovil.databinding.ItemSectionTitleBinding
import com.ziracode.madmovil.databinding.ItemStopLineBinding
import com.ziracode.madmovil.domain.CrtmStopLine
import com.ziracode.madmovil.domain.DayType
import com.ziracode.madmovil.domain.StopLines
import com.ziracode.madmovil.domain.EmtStopLine
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.NearbyStop
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.ScheduledDeparture
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.ui.common.CardGroups
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.common.ModeIcon
import java.time.Instant

/** Timetable departures. Departures already gone (whole-day mode) are dimmed. */
class DeparturesAdapter : RecyclerView.Adapter<DeparturesAdapter.Holder>() {

    private var items: List<ScheduledDeparture> = emptyList()
    private var now: Instant = Instant.now()

    var palette: LinePalette = LinePalette.EMPTY
        set(value) {
            if (field === value) return
            field = value
            notifyDataSetChanged()
        }

    fun submit(departures: List<ScheduledDeparture>, now: Instant) {
        items = departures
        this.now = now
        notifyDataSetChanged()
    }

    /** First departure not yet gone, to scroll to it. */
    fun firstUpcoming(): Int = items.indexOfFirst { !it.departureAt.isBefore(now) }.coerceAtLeast(0)

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemDepartureBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) =
        holder.bind(items[position], position == 0, position == items.lastIndex)

    inner class Holder(private val b: ItemDepartureBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(dep: ScheduledDeparture, first: Boolean, last: Boolean) {
            val context = b.root.context
            CardGroups.shape(b.card, first, last)
            val time = Display.clock(dep.departureAt)
            b.time.text = time
            Display.paintLineChip(b.lineChip, dep.line, dep.network, palette)
            val headsign = dep.headsign ?: context.getString(R.string.no_destination)
            b.headsign.text = headsign
            b.root.alpha = if (dep.departureAt.isBefore(now)) 0.55f else 1f
            b.card.contentDescription = buildString {
                append(context.getString(R.string.departure_a11y, time, dep.line, headsign))
                if (dep.stale) append(", ").append(context.getString(R.string.stale_timetable))
            }
        }
    }
}

/** Lines of an EMT stop with frequency and service hours; a tap opens the line. */
class StopLinesAdapter(private val onLine: (label: String) -> Unit) : RecyclerView.Adapter<StopLinesAdapter.Holder>() {

    private var items: List<EmtStopLine> = emptyList()

    var palette: LinePalette = LinePalette.EMPTY
        set(value) {
            if (field === value) return
            field = value
            notifyDataSetChanged()
        }

    fun submit(lines: List<EmtStopLine>) {
        items = lines
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemStopLineBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) =
        holder.bind(items[position], position == 0, position == items.lastIndex)

    inner class Holder(private val b: ItemStopLineBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(line: EmtStopLine, first: Boolean, last: Boolean) {
            val context = b.root.context
            CardGroups.shape(b.card, first, last)
            val label = Display.lineLabel(line.label, Network.EMT, palette)
            Display.paintLineChip(b.lineChip, label, Network.EMT, palette)
            b.headsign.text = context.getString(R.string.headsign_to, line.headsign)
            val min = line.minFreqMin
            val max = line.maxFreqMin
            val frequency = when {
                min != null && max != null && min != max ->
                    context.getString(R.string.frequency_range, minOf(min, max), maxOf(min, max))
                min != null || max != null -> context.getString(R.string.frequency_every, min ?: max)
                else -> null
            }
            val hours = if (line.startTime != null && line.stopTime != null) "${line.startTime}–${line.stopTime}" else null
            val day = when (line.dayType) {
                DayType.WEEKDAY -> context.getString(R.string.day_weekday)
                DayType.SATURDAY -> context.getString(R.string.day_saturday)
                DayType.HOLIDAY -> context.getString(R.string.day_holiday)
                DayType.UNKNOWN -> null
            }
            b.frequency.text = listOfNotNull(frequency, hours, day).joinToString(" · ")
            b.card.setOnClickListener { onLine(label) }
            b.card.contentDescription = listOf(
                context.getString(R.string.line_a11y, label),
                b.headsign.text,
                b.frequency.text,
            ).filter { it.isNotBlank() }.joinToString(", ")
        }
    }
}

/**
 * Lines of a CRTM stop: every line that stops here, with its next pass in
 * the coming hours (so a night bus is there in the afternoon too). A tap
 * opens the line when the catalogue resolved it.
 */
class CrtmStopLinesAdapter(private val onLine: (CrtmStopLine) -> Unit) : RecyclerView.Adapter<CrtmStopLinesAdapter.Holder>() {

    private var items: List<CrtmStopLine> = emptyList()
    private var next: Map<String, ScheduledDeparture> = emptyMap()

    /** Hours the next-pass search covered; null while it is not known. */
    private var windowHours: Int? = null

    var palette: LinePalette = LinePalette.EMPTY
        set(value) {
            if (field === value) return
            field = value
            notifyDataSetChanged()
        }

    fun submit(lines: List<CrtmStopLine>, next: Map<String, ScheduledDeparture>, windowHours: Int?) {
        items = lines
        this.next = next
        this.windowHours = windowHours
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemStopLineBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) =
        holder.bind(items[position], position == 0, position == items.lastIndex)

    inner class Holder(private val b: ItemStopLineBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(line: CrtmStopLine, first: Boolean, last: Boolean) {
            val context = b.root.context
            CardGroups.shape(b.card, first, last)
            Display.paintLineChip(b.lineChip, line.label, line.network, palette)
            b.headsign.text = line.name?.let(Display::place) ?: Display.networkNameOrCrtm(context, line.network)
            val dep = next[line.label]
            val hours = windowHours
            val pass = when {
                dep != null -> dep.headsign?.let {
                    context.getString(R.string.line_next_pass_to, Display.clock(dep.departureAt), Display.place(it))
                } ?: context.getString(R.string.line_next_pass, Display.clock(dep.departureAt))
                line.noSchedule -> context.getString(R.string.line_no_timetables)
                hours != null -> context.getString(R.string.line_no_pass_hours, hours)
                else -> null
            }
            val night = if (StopLines.isNight(line.label)) context.getString(R.string.line_night) else null
            b.frequency.text = listOfNotNull(night, pass).joinToString(" · ")
            b.frequency.isVisible = b.frequency.text.isNotEmpty()
            val opens = line.routeId != null
            b.chevron.isVisible = opens
            b.card.isClickable = opens
            b.card.isFocusable = opens
            b.card.setOnClickListener(if (opens) View.OnClickListener { onLine(line) } else null)
            b.card.contentDescription = listOf(
                context.getString(R.string.line_a11y, line.label),
                b.headsign.text,
                b.frequency.text,
            ).filter { it.isNotBlank() }.joinToString(", ")
        }
    }
}

/** Transfers panel: the nearby stops with their lines (tappable). */
class TransfersAdapter(
    private val onStop: (NearbyStop) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private sealed interface Row {
        data class Title(val text: String) : Row
        data class Stop(val stop: NearbyStop, val first: Boolean, val last: Boolean) : Row
    }

    private var rows: List<Row> = emptyList()

    var palette: LinePalette = LinePalette.EMPTY
        set(value) {
            if (field === value) return
            field = value
            notifyDataSetChanged()
        }

    fun submit(stops: List<NearbyStop>, stopsTitle: String) {
        rows = buildList {
            if (stops.isNotEmpty()) {
                add(Row.Title(stopsTitle))
                stops.forEachIndexed { i, s -> add(Row.Stop(s, i == 0, i == stops.lastIndex)) }
            }
        }
        notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) = when (rows[position]) {
        is Row.Title -> 0
        is Row.Stop -> 1
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> TitleHolder(ItemSectionTitleBinding.inflate(inflater, parent, false))
            else -> StopHolder(ItemNearbyStopBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Title -> (holder as TitleHolder).b.title.text = row.text
            is Row.Stop -> (holder as StopHolder).bind(row)
        }
    }

    private class TitleHolder(val b: ItemSectionTitleBinding) : RecyclerView.ViewHolder(b.root)

    private inner class StopHolder(val b: ItemNearbyStopBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Stop) {
            val context = b.root.context
            val stop = row.stop
            CardGroups.shape(b.card, row.first, row.last)
            b.title.text = Display.place(stop.name)
            b.distance.text = context.getString(R.string.distance_m, stop.distanceM)
            val network = stop.networks.firstOrNull() ?: when (stop.stop) {
                is StopRef.Emt -> Network.EMT
                is StopRef.Crtm -> Network.fromCrtmStopCode(stop.stop.code)
            }
            ModeIcon.paint(b.mode.root, network)
            val labels = stop.lines.map { Display.lineLabel(it, network, palette) }.distinct()
            b.chips.removeAllViews()
            labels.take(MAX_CHIPS).forEach { b.chips.addView(Display.lineChipView(b.chips, it, network, palette)) }
            if (labels.size > MAX_CHIPS) {
                b.chips.addView(
                    Display.lineChipView(b.chips, context.getString(R.string.more_lines, labels.size - MAX_CHIPS), Network.UNKNOWN, palette),
                )
            }
            b.card.contentDescription = context.getString(
                R.string.lines_list_a11y,
                "${b.title.text}, ${Display.networkNameOrCrtm(context, network)}, ${b.distance.text}",
                labels.joinToString(", "),
            )
            b.card.setOnClickListener { onStop(stop) }
        }
    }

    private companion object {
        const val MAX_CHIPS = 8
    }
}
