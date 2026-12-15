package com.ziracode.madmovil.ui.search

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.ziracode.madmovil.R
import com.ziracode.madmovil.databinding.ItemLineResultBinding
import com.ziracode.madmovil.databinding.ItemNearbyStopBinding
import com.ziracode.madmovil.databinding.ItemRecentBinding
import com.ziracode.madmovil.databinding.ItemRecentsHeaderBinding
import com.ziracode.madmovil.databinding.ItemSectionTitleBinding
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.LineResult
import com.ziracode.madmovil.domain.Recent
import com.ziracode.madmovil.domain.SearchResults
import com.ziracode.madmovil.domain.StopResult
import com.ziracode.madmovil.ui.common.CardGroups
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.common.ModeIcon
import com.ziracode.madmovil.ui.common.RecentRow

/** Search results grouped as lines, then stops. */
class SearchAdapter(
    private val onLine: (LineResult) -> Unit,
    private val onStop: (StopResult) -> Unit,
    private val onRecent: (Recent) -> Unit,
    private val onClearRecents: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private sealed interface Row {
        data class Title(val text: String) : Row
        data class Line(val line: LineResult, val first: Boolean, val last: Boolean) : Row
        data class Stop(val stop: StopResult, val first: Boolean, val last: Boolean) : Row
        data object RecentsHeader : Row
        data class RecentItem(val recent: Recent, val first: Boolean, val last: Boolean) : Row
    }

    /** Before typing: the stops and lines opened lately. */
    fun submitRecents(recents: List<Recent>) {
        rows = buildList {
            if (recents.isNotEmpty()) add(Row.RecentsHeader)
            recents.forEachIndexed { i, r -> add(Row.RecentItem(r, i == 0, i == recents.lastIndex)) }
        }
        notifyDataSetChanged()
    }

    private var rows: List<Row> = emptyList()
    var palette: LinePalette = LinePalette.EMPTY

    fun submit(results: SearchResults?, linesTitle: String, stopsTitle: String) {
        rows = buildList {
            val lines = results?.lines.orEmpty()
            val stops = results?.stops.orEmpty()
            if (lines.isNotEmpty()) {
                add(Row.Title(linesTitle))
                lines.forEachIndexed { i, l -> add(Row.Line(l, i == 0, i == lines.lastIndex)) }
            }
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
        is Row.Line -> 1
        is Row.Stop -> 2
        Row.RecentsHeader -> 3
        is Row.RecentItem -> 4
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> TitleHolder(ItemSectionTitleBinding.inflate(inflater, parent, false))
            1 -> LineHolder(ItemLineResultBinding.inflate(inflater, parent, false))
            2 -> StopHolder(ItemNearbyStopBinding.inflate(inflater, parent, false))
            3 -> HeaderHolder(ItemRecentsHeaderBinding.inflate(inflater, parent, false))
            else -> RecentHolder(ItemRecentBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Title -> (holder as TitleHolder).b.title.text = row.text
            is Row.Line -> (holder as LineHolder).bind(row)
            is Row.Stop -> (holder as StopHolder).bind(row)
            Row.RecentsHeader -> (holder as HeaderHolder).b.clearButton.setOnClickListener { onClearRecents() }
            is Row.RecentItem -> RecentRow.bind((holder as RecentHolder).b, row.recent, palette, row.first, row.last, onRecent)
        }
    }

    private class TitleHolder(val b: ItemSectionTitleBinding) : RecyclerView.ViewHolder(b.root)

    private class HeaderHolder(val b: ItemRecentsHeaderBinding) : RecyclerView.ViewHolder(b.root)

    private class RecentHolder(val b: ItemRecentBinding) : RecyclerView.ViewHolder(b.root)

    private inner class LineHolder(val b: ItemLineResultBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Line) {
            val context = b.root.context
            val line = row.line
            CardGroups.shape(b.card, row.first, row.last)
            Display.paintLineChip(b.lineChip, line.label, line.network, palette)
            b.title.text = line.name?.let(Display::place) ?: line.label
            b.subtitle.text = Display.networkNameOrCrtm(context, line.network)
            b.card.contentDescription = "${context.getString(R.string.line_a11y, line.label)}, ${b.title.text}, ${b.subtitle.text}"
            b.card.setOnClickListener { onLine(line) }
        }
    }

    private inner class StopHolder(val b: ItemNearbyStopBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Stop) {
            val context = b.root.context
            val stop = row.stop
            CardGroups.shape(b.card, row.first, row.last)
            b.title.text = Display.place(stop.name)
            ModeIcon.paint(b.mode.root, stop.mainNetwork)
            val family = stop.networks.ifEmpty { listOf(stop.mainNetwork) }
                .joinToString(" · ") { Display.networkNameOrCrtm(context, it) }
            // Here the code is shown: people search by it.
            b.subtitle.isVisible = true
            b.subtitle.text = listOfNotNull(context.getString(R.string.stop_code, stop.stop.code), stop.municipality).joinToString(" · ")
            b.distance.isVisible = false
            Display.fillLineChips(b.chips, stop.lines, stop.mainNetwork, palette)
            b.card.contentDescription = context.getString(
                R.string.lines_list_a11y,
                "${b.title.text}, $family, ${b.subtitle.text}",
                stop.lines.joinToString(", ") { Display.lineLabel(it, stop.mainNetwork, palette) },
            )
            b.card.setOnClickListener { onStop(stop) }
        }
    }
}
