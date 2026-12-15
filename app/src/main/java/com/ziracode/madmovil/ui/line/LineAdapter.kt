package com.ziracode.madmovil.ui.line

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.ziracode.madmovil.R
import com.ziracode.madmovil.databinding.ItemCollapsibleHeaderBinding
import com.ziracode.madmovil.databinding.ItemInfoCardBinding
import com.ziracode.madmovil.databinding.ItemLineStopBinding
import com.ziracode.madmovil.databinding.ItemSectionTitleBinding
import com.ziracode.madmovil.domain.LineStop

/** Line screen rows: section titles, info cards (notices, hours) and the stops diagram. */
class LineAdapter(
    private val onStop: (LineStop) -> Unit,
    private val onLink: (String) -> Unit,
    private val onToggle: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed interface Row {
        data class Title(val text: String) : Row
        /** Folding title of the notices, with how many there are. */
        data class Collapsible(val text: String, val count: Int, val expanded: Boolean) : Row
        data class Info(val title: String?, val body: String, val link: String? = null, val linkText: String? = null) : Row
        data class Stop(val stop: LineStop, val number: Int, val first: Boolean, val last: Boolean) : Row
    }

    private var rows: List<Row> = emptyList()

    /** Line colour (opaque ARGB) for the diagram bar and dots. */
    var lineColor: Int = 0xFF6B6B6B.toInt()

    fun submit(newRows: List<Row>) {
        rows = newRows
        notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) = when (rows[position]) {
        is Row.Title -> 0
        is Row.Info -> 1
        is Row.Stop -> 2
        is Row.Collapsible -> 3
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> TitleHolder(ItemSectionTitleBinding.inflate(inflater, parent, false))
            1 -> InfoHolder(ItemInfoCardBinding.inflate(inflater, parent, false))
            3 -> CollapsibleHolder(ItemCollapsibleHeaderBinding.inflate(inflater, parent, false))
            else -> StopHolder(ItemLineStopBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Title -> (holder as TitleHolder).b.title.text = row.text
            is Row.Info -> (holder as InfoHolder).bind(row)
            is Row.Stop -> (holder as StopHolder).bind(row)
            is Row.Collapsible -> (holder as CollapsibleHolder).bind(row)
        }
    }

    private inner class CollapsibleHolder(val b: ItemCollapsibleHeaderBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Collapsible) {
            val context = b.root.context
            b.title.text = row.text
            b.badge.text = java.text.NumberFormat.getIntegerInstance().format(row.count)
            b.chevron.rotation = if (row.expanded) 180f else 0f
            b.row.contentDescription = context.resources.getQuantityString(R.plurals.line_incidents_a11y, row.count, row.count)
            // TalkBack reads it as a heading that expands or collapses.
            ViewCompat.setAccessibilityHeading(b.row, true)
            ViewCompat.setStateDescription(
                b.row,
                context.getString(if (row.expanded) R.string.expanded else R.string.collapsed),
            )
            ViewCompat.replaceAccessibilityAction(
                b.row,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                context.getString(if (row.expanded) R.string.collapse else R.string.expand),
                null,
            )
            b.row.setOnClickListener { onToggle() }
        }
    }

    private class TitleHolder(val b: ItemSectionTitleBinding) : RecyclerView.ViewHolder(b.root)

    private inner class InfoHolder(val b: ItemInfoCardBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Info) {
            b.title.isVisible = row.title != null
            b.title.text = row.title
            b.body.text = row.body
            b.link.isVisible = row.link != null
            b.link.text = row.linkText
            b.link.setOnClickListener { row.link?.let(onLink) }
        }
    }

    private inner class StopHolder(val b: ItemLineStopBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Stop) {
            val context = b.root.context
            val stop = row.stop
            b.name.text = com.ziracode.madmovil.ui.common.Display.place(stop.name)
            // The number stays for TalkBack only: people recognise stops by name.
            b.code.isVisible = false
            // Terminals have no bar beyond them; the dot ring takes the line colour.
            b.barTop.visibility = if (row.first) android.view.View.INVISIBLE else android.view.View.VISIBLE
            b.barBottom.visibility = if (row.last) android.view.View.INVISIBLE else android.view.View.VISIBLE
            b.barTop.setBackgroundColor(lineColor)
            b.barBottom.setBackgroundColor(lineColor)
            (b.dot.background.mutate() as? GradientDrawable)?.setStroke(
                (3 * context.resources.displayMetrics.density).toInt(),
                ColorStateList.valueOf(lineColor),
            )
            b.row.contentDescription = context.getString(R.string.line_stop_a11y, row.number, stop.name, stop.stop.code)
            b.row.setOnClickListener { onStop(stop) }
        }
    }
}
