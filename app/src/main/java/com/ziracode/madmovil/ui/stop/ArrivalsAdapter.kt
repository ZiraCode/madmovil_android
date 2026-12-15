package com.ziracode.madmovil.ui.stop

import android.content.res.ColorStateList
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.ziracode.madmovil.R
import com.ziracode.madmovil.databinding.ItemArrivalBinding
import com.ziracode.madmovil.domain.AlertTracker
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.ArrivalAlert
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.ui.common.CardGroups
import com.ziracode.madmovil.ui.common.Display
import java.time.Instant

/**
 * Arrivals board rows. The time left is recomputed from [now] without
 * touching the network: [tick] repaints only that part.
 */
class ArrivalsAdapter : ListAdapter<Arrival, ArrivalsAdapter.Holder>(DIFF) {

    var now: Instant = Instant.now()
        private set

    /** Official line colours; repaints when the catalogue arrives. */
    var palette: LinePalette = LinePalette.EMPTY
        set(value) {
            if (field === value) return
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    /** Alerts in progress: their rows get a bell. */
    var alerts: List<ArrivalAlert> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount)
        }

    /** The stop of this board (alerts of other stops never match). */
    var stop: StopRef? = null

    /** Tap on a row that can get an alert, or that has one. */
    var onArrivalClick: ((Arrival) -> Unit)? = null

    fun alertFor(arrival: Arrival): ArrivalAlert? {
        val stop = stop ?: return null
        return alerts.firstOrNull { AlertTracker.matches(it, stop, arrival, now) }
    }

    fun tick(instant: Instant) {
        now = instant
        notifyItemRangeChanged(0, itemCount, PAYLOAD_TIME)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemArrivalBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position), position == 0, position == itemCount - 1)
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_TIME }) {
            holder.bindTime(getItem(position))
        } else {
            onBindViewHolder(holder, position)
        }
    }

    inner class Holder(private val b: ItemArrivalBinding) : RecyclerView.ViewHolder(b.root) {

        private val context get() = b.root.context

        fun bind(arrival: Arrival, first: Boolean, last: Boolean) {
            CardGroups.shape(b.card, first, last)
            Display.paintLineChip(b.lineChip, arrival.line, arrival.network, palette)

            b.destination.text = arrival.destination?.let(Display::place) ?: context.getString(R.string.no_destination)
            b.destination.paintFlags = if (arrival.canceled) {
                b.destination.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                b.destination.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }

            // Live is the norm: only scheduled times carry a mark (glyph + spoken text).
            b.scheduledIcon.isVisible = !arrival.realtime

            val details = details(arrival)
            b.details.text = details
            b.details.isVisible = details.isNotEmpty()
            b.root.alpha = if (arrival.canceled) 0.6f else 1f
            bindTime(arrival)
        }

        private fun bindAlert(arrival: Arrival): Boolean {
            val alerted = alertFor(arrival) != null
            b.alertIcon.isVisible = alerted
            val tappable = alerted || AlertTracker.canAlert(arrival, now)
            if (tappable) {
                b.card.setOnClickListener { onArrivalClick?.invoke(arrival) }
                ViewCompat.replaceAccessibilityAction(
                    b.card,
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                    context.getString(if (alerted) R.string.alert_row_action_edit else R.string.alert_row_action),
                    null,
                )
            } else {
                b.card.setOnClickListener(null)
                b.card.isClickable = false
                ViewCompat.replaceAccessibilityAction(
                    b.card,
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                    null,
                    null,
                )
            }
            return alerted
        }

        fun bindTime(arrival: Arrival) {
            val alerted = bindAlert(arrival)
            val minutes = arrival.minutesUntil(now)
            b.minutes.text = Display.timeBig(context, arrival, now)
            val timeLeft = when {
                arrival.canceled -> context.getString(R.string.canceled)
                arrival.beyondHorizon -> context.getString(R.string.beyond_horizon_a11y)
                minutes == 0L -> context.getString(R.string.arriving_a11y)
                else -> context.resources.getQuantityString(R.plurals.minutes_a11y, minutes.toInt(), minutes.toInt())
            }
            b.card.contentDescription = context.getString(
                R.string.arrival_a11y,
                arrival.line,
                arrival.destination ?: context.getString(R.string.no_destination),
                timeLeft,
                listOfNotNull(
                    context.getString(if (arrival.realtime) R.string.realtime_live else R.string.realtime_scheduled),
                    b.details.text,
                    if (alerted) context.getString(R.string.alert_row_set) else null,
                )
                    .filter { it.isNotBlank() }
                    .joinToString(", "),
            )
        }

        /** Clock time plus whatever the row needs: platform, delay, extra train, old timetable. */
        private fun details(arrival: Arrival): String = buildList {
            if (!arrival.beyondHorizon) add(Display.clock(arrival.estimatedAt))
            // "Vía" for Cercanías tracks, "Andén" for metro and light rail sides.
            arrival.platform?.let {
                add(context.getString(if (arrival.network == Network.CERCANIAS) R.string.platform else R.string.platform_metro, it))
            }
            arrival.delaySec?.takeIf { it >= 60 }?.let { add(context.getString(R.string.delay_minutes, it / 60)) }
            if (arrival.added) add(context.getString(R.string.added_train))
            if (arrival.stale) add(context.getString(R.string.stale_timetable))
        }.joinToString(" · ")
    }

    private companion object {
        const val PAYLOAD_TIME = "time"

        val DIFF = object : DiffUtil.ItemCallback<Arrival>() {
            override fun areItemsTheSame(a: Arrival, b: Arrival) =
                a.line == b.line && a.destination == b.destination && a.scheduledAt == b.scheduledAt &&
                    (a.scheduledAt != null || a.estimatedAt == b.estimatedAt)

            override fun areContentsTheSame(a: Arrival, b: Arrival) = a == b
        }
    }
}
