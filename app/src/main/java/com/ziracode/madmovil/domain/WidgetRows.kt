package com.ziracode.madmovil.domain

import java.time.Duration
import java.time.Instant

/**
 * What the home screen widget shows at a given moment, from the arrivals of
 * its last update. A widget cannot redraw itself: its countdowns are system
 * Chronometers, which keep counting below zero. So a row only gets a
 * countdown while a whole minute is left (the board says "Due" below that),
 * and the widget is redrawn from these arrivals, without the network, at
 * [nextChange].
 */
object WidgetRows {

    /** Under this, the row says "Due" (like the board, where 0 minutes is "Due"). */
    val DUE_WITHIN: Duration = Duration.ofSeconds(60)

    /** A due vehicle stays this long past its time, then the next one moves up. */
    val KEEP_DUE_FOR: Duration = Duration.ofSeconds(60)

    sealed interface Time {
        data object BeyondHorizon : Time
        data object Due : Time
        data class Countdown(val until: Instant) : Time
    }

    data class Row(val arrival: Arrival, val time: Time)

    /** The first [max] arrivals still worth showing at [now], in order. */
    fun rows(arrivals: List<Arrival>, now: Instant, max: Int = 3): List<Row> = arrivals
        .filter { it.beyondHorizon || it.estimatedAt.plus(KEEP_DUE_FOR).isAfter(now) }
        .take(max)
        .map { Row(it, time(it, now)) }

    fun time(arrival: Arrival, now: Instant): Time = when {
        arrival.beyondHorizon -> Time.BeyondHorizon
        Duration.between(now, arrival.estimatedAt) < DUE_WITHIN -> Time.Due
        else -> Time.Countdown(arrival.estimatedAt)
    }

    /** When [rows] stop being right: a countdown reaches its last minute, or a due row goes. */
    fun nextChange(rows: List<Row>): Instant? = rows.mapNotNull { row ->
        when (row.time) {
            is Time.Countdown -> row.arrival.estimatedAt.minus(DUE_WITHIN)
            Time.Due -> row.arrival.estimatedAt.plus(KEEP_DUE_FOR)
            Time.BeyondHorizon -> null
        }
    }.minOrNull()
}
