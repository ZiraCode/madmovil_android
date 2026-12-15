package com.ziracode.madmovil.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.TaskStackBuilder
import com.ziracode.madmovil.MainActivity
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.Favorite
import com.ziracode.madmovil.domain.LineColors
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.home.HomeAdapter
import com.ziracode.madmovil.ui.stop.StopActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/**
 * Home screen widget: one favourite stop with its next three arrivals (its
 * chosen lines, like the home screen). Asks the API only on the system's
 * 30-minute update, on a tap of its refresh button and when the app opens
 * (at most every few minutes): never on its own in the background beyond
 * that (EMT quota). Countdowns are system Chronometers, so they stay right
 * between refreshes.
 */
class FavoriteStopWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context, ids)

    override fun onDeleted(context: Context, ids: IntArray) {
        val store = WidgetStore(context)
        ids.forEach(store::remove)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) refresh(context, intArrayOf(id))
            return
        }
        super.onReceive(context, intent)
    }

    private fun refresh(context: Context, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                // A broadcast may run for about 10 s: stop waiting before that.
                withTimeoutOrNull(BROADCAST_BUDGET_MS) { ids.forEach { update(context.applicationContext, it) } }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.ziracode.madmovil.widget.REFRESH"

        private const val BROADCAST_BUDGET_MS = 9_000L
        private val MIN_GAP_ON_OPEN: Duration = Duration.ofMinutes(2)

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        private val ROWS = listOf(
            Row(R.id.row0, R.id.chipBackground0, R.id.line0, R.id.destination0, R.id.countdown0, R.id.clock0),
            Row(R.id.row1, R.id.chipBackground1, R.id.line1, R.id.destination1, R.id.countdown1, R.id.clock1),
            Row(R.id.row2, R.id.chipBackground2, R.id.line2, R.id.destination2, R.id.countdown2, R.id.clock2),
        )

        /** The app came to the front: refresh widgets whose data is a few minutes old. */
        fun refreshOnAppOpen(context: Context) {
            val store = WidgetStore(context)
            val now = Instant.now()
            val stale = ids(context).filter { id ->
                val updated = store.get(id)?.updatedAt ?: return@filter false
                Duration.between(updated, now) >= MIN_GAP_ON_OPEN
            }
            if (stale.isNotEmpty()) context.sendBroadcast(updateIntent(context, stale.toIntArray()))
        }

        /** First draw after the configuration screen. */
        fun refreshNow(context: Context, id: Int) = context.sendBroadcast(updateIntent(context, intArrayOf(id)))

        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, FavoriteStopWidget::class.java))

        private fun updateIntent(context: Context, ids: IntArray) =
            Intent(context, FavoriteStopWidget::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)

        private suspend fun update(context: Context, id: Int) {
            val manager = AppWidgetManager.getInstance(context)
            val store = WidgetStore(context)
            val config = store.get(id)
            if (config == null) {
                manager.updateAppWidget(id, message(context, id, null, context.getString(R.string.widget_not_set)))
                return
            }
            val graph = context.appGraph
            val stop = StopRef.fromFavoriteId(config.stopId)
            val favorite = graph.favorites.get(stop)
            val name = favorite?.title ?: config.name

            // Shown while the answer comes (only the status line changes).
            manager.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_stop).apply {
                setTextViewText(R.id.status, context.getString(R.string.widget_updating))
            })

            graph.lines.ensureLoaded()
            when (val result = graph.stops.board(stop)) {
                is ApiResult.Success -> {
                    val now = Instant.now()
                    val chosen = favorite ?: Favorite(config.stopId, config.name, savedAt = "")
                    val arrivals = HomeAdapter.nextArrivals(chosen, result.data.arrivals)
                    manager.updateAppWidget(
                        id,
                        board(context, id, stop, name, arrivals, graph.lines.palette.value, now, result.data.realtimeAvailable),
                    )
                    store.put(id, config.copy(name = name, updatedAt = now))
                }
                is ApiResult.Failure -> {
                    val text = if (config.updatedAt == null) {
                        Display.problemShort(context, result)
                    } else {
                        context.getString(R.string.widget_failed, Display.clock(config.updatedAt))
                    }
                    if (config.updatedAt == null) {
                        manager.updateAppWidget(id, message(context, id, stop, text, name))
                    } else {
                        manager.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_stop).apply {
                            setTextViewText(R.id.status, text)
                        })
                    }
                }
            }
        }

        private fun board(
            context: Context,
            id: Int,
            stop: StopRef,
            name: String,
            arrivals: List<Arrival>,
            palette: LinePalette,
            now: Instant,
            realtime: Boolean,
        ): RemoteViews {
            val views = base(context, id, stop, name)
            val updated = context.getString(R.string.widget_updated, Display.clock(now))
            views.setTextViewText(
                R.id.status,
                if (realtime) updated else context.getString(R.string.widget_scheduled, updated),
            )
            views.setViewVisibility(R.id.message, if (arrivals.isEmpty()) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.message, context.getString(R.string.widget_no_arrivals))
            ROWS.forEachIndexed { index, row ->
                val arrival = arrivals.getOrNull(index)
                views.setViewVisibility(row.root, if (arrival == null) View.GONE else View.VISIBLE)
                if (arrival != null) row.bind(context, views, arrival, palette, now)
            }
            return views
        }

        private fun message(context: Context, id: Int, stop: StopRef?, text: String, name: String? = null): RemoteViews {
            val views = base(context, id, stop, name ?: context.getString(R.string.app_name))
            views.setTextViewText(R.id.status, "")
            views.setViewVisibility(R.id.message, View.VISIBLE)
            views.setTextViewText(R.id.message, text)
            ROWS.forEach { views.setViewVisibility(it.root, View.GONE) }
            return views
        }

        /** Name and taps: the body opens the stop (or the app), the button refreshes. */
        private fun base(context: Context, id: Int, stop: StopRef?, name: String): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_stop)
            views.setTextViewText(R.id.stopName, Display.place(name))
            val open = if (stop != null) {
                TaskStackBuilder.create(context)
                    .addNextIntentWithParentStack(StopActivity.intent(context, stop, name))
                    .getPendingIntent(id, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            } else {
                PendingIntent.getActivity(
                    context,
                    id,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            views.setOnClickPendingIntent(R.id.widgetRoot, open)
            val refresh = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, FavoriteStopWidget::class.java)
                    .setAction(ACTION_REFRESH)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.refresh, refresh)
            return views
        }
    }

    private data class Row(val root: Int, val chip: Int, val line: Int, val destination: Int, val countdown: Int, val clock: Int) {

        fun bind(context: Context, views: RemoteViews, arrival: Arrival, palette: LinePalette, now: Instant) {
            val colors = LineColors.chip(arrival.line, arrival.network, palette)
            views.setTextViewText(line, Display.lineLabel(arrival.line, arrival.network, palette))
            views.setTextColor(line, opaque(colors.text))
            views.setInt(chip, "setColorFilter", opaque(colors.background))
            val destinationText = arrival.destination?.let(Display::place) ?: context.getString(R.string.no_destination)
            views.setTextViewText(destination, destinationText)
            if (arrival.beyondHorizon) {
                views.setViewVisibility(countdown, View.GONE)
                views.setTextViewText(clock, context.getString(R.string.beyond_horizon))
            } else {
                val left = Duration.between(now, arrival.estimatedAt).toMillis().coerceAtLeast(0)
                views.setViewVisibility(countdown, View.VISIBLE)
                views.setChronometer(countdown, SystemClock.elapsedRealtime() + left, null, true)
                views.setChronometerCountDown(countdown, true)
                views.setTextViewText(clock, Display.clock(arrival.estimatedAt))
            }
            views.setContentDescription(
                root,
                context.getString(
                    R.string.widget_row_a11y,
                    arrival.line,
                    destinationText,
                    if (arrival.beyondHorizon) context.getString(R.string.beyond_horizon_a11y) else Display.clock(arrival.estimatedAt),
                ),
            )
        }

        private fun opaque(rgb: Int): Int = rgb or (0xFF shl 24)
    }
}
