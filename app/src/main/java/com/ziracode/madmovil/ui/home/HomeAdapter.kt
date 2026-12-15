package com.ziracode.madmovil.ui.home

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.recyclerview.widget.RecyclerView
import com.ziracode.madmovil.R
import com.ziracode.madmovil.databinding.ItemBannerBinding
import com.ziracode.madmovil.databinding.ItemEditBarBinding
import com.ziracode.madmovil.databinding.ItemEmptyStateBinding
import com.ziracode.madmovil.databinding.ItemFavoriteBinding
import com.ziracode.madmovil.databinding.ItemFavoriteEditBinding
import com.ziracode.madmovil.databinding.ItemNearbyStopBinding
import com.ziracode.madmovil.databinding.ItemRecentBinding
import com.ziracode.madmovil.databinding.ItemSectionTitleBinding
import com.ziracode.madmovil.databinding.ViewFavoriteRowBinding
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.ArrivalGroup
import com.ziracode.madmovil.domain.ArrivalGroups
import com.ziracode.madmovil.domain.Favorite
import com.ziracode.madmovil.domain.Favorites
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Recent
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.StopResult
import com.ziracode.madmovil.ui.common.CardGroups
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.common.ModeIcon
import com.ziracode.madmovil.ui.common.RecentRow
import java.time.Duration
import java.time.Instant

/** Rows of the home panels: favourites, nearby stops, empty states, a status strip. */
class HomeAdapter(private val callbacks: Callbacks) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    interface Callbacks {
        fun openStop(stop: StopRef, name: String)
        fun editFavorite(favorite: Favorite)
        fun removeFavorite(favorite: Favorite)
        fun moveFavorite(favorite: Favorite, delta: Int)
        fun setEditing(editing: Boolean)
        fun startDrag(holder: RecyclerView.ViewHolder)
        fun messageAction(action: MessageAction)
        fun openRecent(recent: Recent)
    }

    enum class MessageAction { USE_LOCATION, RETRY_NEARBY, SEARCH }

    sealed interface Row {
        data class Title(val text: String) : Row
        data class Banner(val text: String) : Row
        data class Fav(
            val favorite: Favorite,
            val board: FavoriteBoard?,
            val first: Boolean,
            val last: Boolean,
            val index: Int,
            val count: Int,
        ) : Row
        /** "Edit" above the favourites; in edit mode, a hint and "Done". */
        data class EditBar(val editing: Boolean) : Row

        /** A favourite in edit mode: header only, handle, pencil and bin. */
        data class FavEdit(
            val favorite: Favorite,
            val board: FavoriteBoard?,
            val first: Boolean,
            val last: Boolean,
            val index: Int,
            val count: Int,
        ) : Row
        data class Nearby(val stop: StopResult, val first: Boolean, val last: Boolean) : Row
        data class RecentItem(val recent: Recent, val first: Boolean, val last: Boolean) : Row
        data class Empty(
            @DrawableRes val icon: Int,
            val title: String?,
            val text: String,
            val action: String? = null,
            val actionId: MessageAction? = null,
        ) : Row
    }

    private var rows: List<Row> = emptyList()
    var now: Instant = Instant.now()
    var palette: LinePalette = LinePalette.EMPTY

    /** While a favourite is being dragged the list is not redrawn under the finger. */
    var dragging = false

    fun submit(newRows: List<Row>) {
        if (dragging) return
        rows = newRows
        notifyDataSetChanged()
    }

    /** Favourite in edit mode at [position], if that row is one. */
    fun editedFavoriteAt(position: Int): Favorite? = (rows.getOrNull(position) as? Row.FavEdit)?.favorite

    /** Place of the row at [position] among the favourites (rows above them don't count). */
    fun favoriteIndexAt(position: Int): Int = position - rows.indexOfFirst { it is Row.FavEdit }

    /** Live move while dragging; the store is told once, on drop. */
    fun moveRow(from: Int, to: Int): Boolean {
        if (editedFavoriteAt(from) == null || editedFavoriteAt(to) == null) return false
        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
        notifyItemMoved(from, to)
        return true
    }

    /** Lifts the card being dragged (Material's dragged state). */
    fun setDragged(holder: RecyclerView.ViewHolder, dragged: Boolean) {
        (holder as? FavEditHolder)?.b?.card?.isDragged = dragged
    }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) = when (rows[position]) {
        is Row.Title -> 0
        is Row.Fav -> 1
        is Row.Nearby -> 2
        is Row.Empty -> 3
        is Row.Banner -> 4
        is Row.RecentItem -> 5
        is Row.EditBar -> 6
        is Row.FavEdit -> 7
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> TitleHolder(ItemSectionTitleBinding.inflate(inflater, parent, false))
            1 -> FavHolder(ItemFavoriteBinding.inflate(inflater, parent, false))
            2 -> NearbyHolder(ItemNearbyStopBinding.inflate(inflater, parent, false))
            3 -> EmptyHolder(ItemEmptyStateBinding.inflate(inflater, parent, false))
            4 -> BannerHolder(ItemBannerBinding.inflate(inflater, parent, false))
            6 -> EditBarHolder(ItemEditBarBinding.inflate(inflater, parent, false))
            7 -> FavEditHolder(ItemFavoriteEditBinding.inflate(inflater, parent, false))
            else -> RecentHolder(ItemRecentBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Title -> (holder as TitleHolder).b.title.text = row.text
            is Row.Banner -> (holder as BannerHolder).b.text.text = row.text
            is Row.Fav -> (holder as FavHolder).bind(row)
            is Row.EditBar -> (holder as EditBarHolder).bind(row)
            is Row.FavEdit -> (holder as FavEditHolder).bind(row)
            is Row.Nearby -> (holder as NearbyHolder).bind(row)
            is Row.Empty -> (holder as EmptyHolder).bind(row)
            is Row.RecentItem ->
                RecentRow.bind((holder as RecentHolder).b, row.recent, palette, row.first, row.last, callbacks::openRecent)
        }
    }

    private class TitleHolder(val b: ItemSectionTitleBinding) : RecyclerView.ViewHolder(b.root)

    private class BannerHolder(val b: ItemBannerBinding) : RecyclerView.ViewHolder(b.root)

    private class RecentHolder(val b: ItemRecentBinding) : RecyclerView.ViewHolder(b.root)

    private inner class FavHolder(val b: ItemFavoriteBinding) : RecyclerView.ViewHolder(b.root) {

        fun bind(row: Row.Fav) {
            val context = b.root.context
            val fav = row.favorite
            val stop = fav.stop
            val board = row.board?.board?.takeIf { Duration.between(it.fetchedAt, now) < TOO_OLD }
            CardGroups.shape(b.card, row.first, row.last)

            val network = ModeIcon.networkOf(stop, row.board?.board?.arrivals?.firstOrNull()?.network)
            ModeIcon.paint(b.mode.root, network)
            b.title.text = Display.place(fav.title)
            b.subtitle.isVisible = fav.alias != null
            b.subtitle.text = Display.place(fav.name)

            val groups = board?.let { ArrivalGroups.of(it.arrivals, now, fav.lines) }.orEmpty()
            val inflater = LayoutInflater.from(context)
            b.rows.removeAllViews()
            groups.forEach { group -> b.rows.addView(groupRow(inflater, group)) }
            b.rows.isVisible = groups.isNotEmpty()

            val problem = row.board?.problem
            val loading = row.board == null
            val status = when {
                groups.isNotEmpty() || loading -> null
                board != null -> context.getString(R.string.favorite_no_arrivals)
                problem != null -> Display.problemShort(context, problem)
                else -> context.getString(R.string.no_data)
            }
            b.skeleton.isVisible = loading
            b.status.isVisible = status != null
            b.status.text = status
            val stale = board != null && problem != null
            b.staleIcon.isVisible = stale

            b.card.contentDescription = buildString {
                append(fav.title).append(". ")
                if (fav.alias != null) append(fav.name).append(". ")
                append(Display.networkNameOrCrtm(context, network)).append(". ")
                if (stale) append(context.getString(R.string.stale_a11y, Display.clock(board!!.fetchedAt))).append(". ")
                when {
                    groups.isNotEmpty() -> append(groups.joinToString(". ") { groupA11y(it) })
                    loading -> append(context.getString(R.string.favorite_loading))
                    else -> append(status)
                }
            }
            b.card.setOnClickListener { callbacks.openStop(stop, fav.name) }
            // Shortcut to edit mode (the visible way is the "Edit" button above).
            b.card.setOnLongClickListener {
                callbacks.setEditing(true)
                true
            }
            ViewCompat.replaceAccessibilityAction(
                b.card,
                AccessibilityActionCompat.ACTION_LONG_CLICK,
                context.getString(R.string.favorites_edit),
                null,
            )
        }

        private fun groupRow(inflater: LayoutInflater, group: ArrivalGroup): android.view.View {
            val context = b.root.context
            val r = ViewFavoriteRowBinding.inflate(inflater, b.rows, false)
            Display.paintLineChip(r.lineChip, Display.lineLabel(group.line, group.network, palette), group.network, palette)
            r.destination.text = Display.place(group.destination.orEmpty())
            r.scheduled.isVisible = !group.next.realtime
            r.first.text = Display.timeBig(context, group.next, now)
            val after = group.arrivals.getOrNull(1)
            r.second.isVisible = after != null
            r.second.text = after?.let { Display.timeCompact(context, it, now) }
            return r.root
        }

        private fun groupA11y(group: ArrivalGroup): String {
            val context = b.root.context
            val next = group.next
            val first = context.getString(
                R.string.arrival_a11y,
                group.line,
                group.destination.orEmpty(),
                Display.timeLeftA11y(context, next, now),
                context.getString(if (next.realtime) R.string.realtime_live else R.string.realtime_scheduled),
            )
            val after = group.arrivals.getOrNull(1) ?: return first
            return first + ", " + context.getString(R.string.arrival_then_a11y, Display.timeLeftA11y(context, after, now))
        }
    }

    private inner class EditBarHolder(val b: ItemEditBarBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.EditBar) {
            val context = b.root.context
            b.hint.isVisible = row.editing
            b.action.setText(if (row.editing) R.string.done else R.string.edit)
            b.action.setIconResource(if (row.editing) R.drawable.ic_check else R.drawable.ic_edit)
            b.action.contentDescription = if (row.editing) null else context.getString(R.string.favorites_edit)
            b.action.setOnClickListener { callbacks.setEditing(!row.editing) }
        }
    }

    private inner class FavEditHolder(val b: ItemFavoriteEditBinding) : RecyclerView.ViewHolder(b.root) {

        private val accessibilityActions = mutableListOf<Int>()

        @SuppressLint("ClickableViewAccessibility") // TalkBack moves cards with the card's actions.
        fun bind(row: Row.FavEdit) {
            val context = b.root.context
            val fav = row.favorite
            CardGroups.shape(b.card, row.first, row.last)
            val network = ModeIcon.networkOf(fav.stop, row.board?.board?.arrivals?.firstOrNull()?.network)
            ModeIcon.paint(b.mode.root, network)
            val title = Display.place(fav.title)
            b.title.text = title
            b.subtitle.isVisible = fav.alias != null
            b.subtitle.text = Display.place(fav.name)

            b.handle.isVisible = row.count > 1
            b.handle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) callbacks.startDrag(this)
                false
            }
            b.edit.contentDescription = context.getString(R.string.favorite_edit_named, title)
            ViewCompat.setTooltipText(b.edit, context.getString(R.string.favorite_edit))
            b.edit.setOnClickListener { callbacks.editFavorite(fav) }
            b.remove.contentDescription = context.getString(R.string.favorite_remove_named, title)
            ViewCompat.setTooltipText(b.remove, context.getString(R.string.remove))
            b.remove.setOnClickListener { callbacks.removeFavorite(fav) }

            b.card.contentDescription = buildString {
                append(fav.title).append(". ")
                if (fav.alias != null) append(fav.name).append(". ")
                append(Display.networkNameOrCrtm(context, network))
            }
            b.card.setOnClickListener { callbacks.editFavorite(fav) }
            ViewCompat.replaceAccessibilityAction(
                b.card,
                AccessibilityActionCompat.ACTION_CLICK,
                context.getString(R.string.favorite_edit),
                null,
            )
            // TalkBack: reorder without dragging.
            accessibilityActions.forEach { ViewCompat.removeAccessibilityAction(b.card, it) }
            accessibilityActions.clear()
            if (row.index > 0) {
                accessibilityActions += ViewCompat.addAccessibilityAction(b.card, context.getString(R.string.move_up)) { _, _ ->
                    callbacks.moveFavorite(fav, -1)
                    true
                }
            }
            if (row.index < row.count - 1) {
                accessibilityActions += ViewCompat.addAccessibilityAction(b.card, context.getString(R.string.move_down)) { _, _ ->
                    callbacks.moveFavorite(fav, 1)
                    true
                }
            }
        }
    }

    private inner class NearbyHolder(val b: ItemNearbyStopBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Nearby) {
            val context = b.root.context
            val stop = row.stop
            CardGroups.shape(b.card, row.first, row.last)
            ModeIcon.paint(b.mode.root, stop.mainNetwork)
            b.title.text = Display.place(stop.name)
            b.distance.text = context.getString(R.string.distance_m, stop.distanceM ?: 0)
            Display.fillLineChips(b.chips, stop.lines, stop.mainNetwork, palette, max = 6)
            b.card.contentDescription = context.getString(
                R.string.lines_list_a11y,
                "${stop.name}, ${Display.networkNameOrCrtm(context, stop.mainNetwork)}, ${b.distance.text}",
                stop.lines.joinToString(", ") { Display.lineLabel(it, stop.mainNetwork, palette) },
            )
            b.card.setOnClickListener { callbacks.openStop(stop.stop, stop.name) }
        }
    }

    private inner class EmptyHolder(val b: ItemEmptyStateBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Empty) {
            b.icon.setImageResource(row.icon)
            b.title.isVisible = row.title != null
            b.title.text = row.title
            b.text.text = row.text
            b.action.isVisible = row.action != null
            b.action.text = row.action
            b.action.setOnClickListener { row.actionId?.let(callbacks::messageAction) }
        }
    }

    companion object {
        /** A board this old is not shown as current: the card says "No data". */
        private val TOO_OLD: Duration = Duration.ofMinutes(10)

        /** Next arrivals of a favourite (widget): its chosen lines (or all), soonest first. */
        fun nextArrivals(fav: Favorite, arrivals: List<Arrival>, max: Int = 3): List<Arrival> = arrivals
            .filter { a -> !a.canceled && (fav.lines.isEmpty() || fav.lines.any { Favorites.matchesLine(a.line, it) }) }
            .sortedWith(compareBy<Arrival> { it.beyondHorizon }.thenBy { it.estimatedAt })
            .take(max)
    }
}
