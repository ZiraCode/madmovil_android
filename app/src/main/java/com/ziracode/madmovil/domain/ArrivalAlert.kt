package com.ziracode.madmovil.domain

import java.time.Duration
import java.time.Instant

/**
 * An arrival alert the user asked for: one vehicle of one line at one stop,
 * with a notification when it is [thresholdMin] minutes away.
 */
data class ArrivalAlert(
    val id: Int,
    val stop: StopRef,
    val stopName: String?,
    val line: String,
    val network: Network,
    val destination: String?,
    val thresholdMin: Int,
    /** Last known arrival time of the tracked vehicle. */
    val estimatedAt: Instant,
    /** Timetable time: identifies a CRTM trip from one board to the next. */
    val scheduledAt: Instant?,
    val realtime: Boolean,
    val createdAt: Instant,
)

/** What to do after looking at a fresh board (or at none). */
sealed interface AlertStep {
    val alert: ArrivalAlert

    /** Still on its way: update the ongoing notification. */
    data class Track(override val alert: ArrivalAlert) : AlertStep

    /** Within the threshold: ring and finish. */
    data class Due(override val alert: ArrivalAlert) : AlertStep

    /** Gone from the board before the threshold. */
    data class Lost(override val alert: ArrivalAlert) : AlertStep

    /** The tracked trip was cancelled. */
    data class Canceled(override val alert: ArrivalAlert) : AlertStep

    /** Tracked for [AlertTracker.MAX_DURATION] without reaching the threshold. */
    data class Expired(override val alert: ArrivalAlert) : AlertStep
}

/**
 * Rules of the arrival alert, without Android: which
 * row of a new board is the tracked vehicle, when to ring and when to stop.
 */
object AlertTracker {

    /** Thresholds offered to the user, in minutes. */
    val THRESHOLDS = listOf(1, 2, 3, 5, 7, 10, 15)

    const val DEFAULT_THRESHOLD = 5

    /** At most this many alerts at once (EMT quota per device). */
    const val MAX_ACTIVE = 2

    val MAX_DURATION: Duration = Duration.ofMinutes(60)

    /** Same cadence as the stop screen: the server micro-caches 30 s. */
    val POLL_PERIOD: Duration = Duration.ofSeconds(30)

    /** Thresholds that make sense for a vehicle [minutesLeft] away. */
    fun thresholdsFor(minutesLeft: Long): List<Int> = THRESHOLDS.filter { it < minutesLeft }

    /** Whether a row of the board can get an alert at all. */
    fun canAlert(arrival: Arrival, now: Instant): Boolean =
        !arrival.canceled && !arrival.beyondHorizon && thresholdsFor(arrival.minutesUntil(now)).isNotEmpty()

    /** The threshold to preselect: the last one used if it fits, else the largest that does. */
    fun preferredThreshold(minutesLeft: Long, lastUsed: Int?): Int? {
        val options = thresholdsFor(minutesLeft)
        return lastUsed?.takeIf { it in options } ?: options.lastOrNull { it <= DEFAULT_THRESHOLD } ?: options.lastOrNull()
    }

    fun start(id: Int, stop: StopRef, stopName: String?, arrival: Arrival, thresholdMin: Int, now: Instant) = ArrivalAlert(
        id = id,
        stop = stop,
        stopName = stopName,
        line = arrival.line,
        network = arrival.network,
        destination = arrival.destination,
        thresholdMin = thresholdMin,
        estimatedAt = arrival.estimatedAt,
        scheduledAt = arrival.scheduledAt,
        realtime = arrival.realtime,
        createdAt = now,
    )

    /**
     * The tracked vehicle among [arrivals], or null if it is gone. A CRTM trip
     * keeps its timetable time; otherwise the row of the same line and
     * destination closest to the last estimate, if close enough: estimates of
     * a far vehicle move more, so the tolerance grows with the time left.
     */
    fun find(alert: ArrivalAlert, arrivals: List<Arrival>, now: Instant): Arrival? {
        val same = arrivals.filter { it.line == alert.line && !it.beyondHorizon && sameDestination(alert.destination, it.destination) }
        alert.scheduledAt?.let { scheduled ->
            same.firstOrNull { it.scheduledAt == scheduled }?.let { return it }
        }
        val tolerance = tolerance(alert, now)
        return same
            .minByOrNull { Duration.between(it.estimatedAt, alert.estimatedAt).abs() }
            ?.takeIf { Duration.between(it.estimatedAt, alert.estimatedAt).abs() <= tolerance }
    }

    /** Whether a board row is the vehicle of [alert] (the bell on the row). */
    fun matches(alert: ArrivalAlert, stop: StopRef, arrival: Arrival, now: Instant): Boolean =
        alert.stop == stop && find(alert, listOf(arrival), now) == arrival

    /**
     * Next state of [alert]. [arrivals] null = no fresh board (offline, rate
     * limited): the last estimate still counts, so the alert rings on time
     * from it rather than not at all.
     */
    fun step(alert: ArrivalAlert, arrivals: List<Arrival>?, now: Instant): AlertStep {
        if (!now.isBefore(alert.createdAt.plus(MAX_DURATION))) return AlertStep.Expired(alert)
        if (arrivals == null) return if (isDue(alert, now)) AlertStep.Due(alert) else AlertStep.Track(alert)
        val found = find(alert, arrivals, now)
            // Gone right at the threshold: it is arriving, not lost.
            ?: return if (isDue(alert, now)) AlertStep.Due(alert) else AlertStep.Lost(alert)
        if (found.canceled) return AlertStep.Canceled(alert)
        val updated = alert.copy(
            estimatedAt = found.estimatedAt,
            scheduledAt = found.scheduledAt ?: alert.scheduledAt,
            realtime = found.realtime,
            destination = alert.destination ?: found.destination,
        )
        return if (isDue(updated, now)) AlertStep.Due(updated) else AlertStep.Track(updated)
    }

    fun isDue(alert: ArrivalAlert, now: Instant): Boolean =
        Duration.between(now, alert.estimatedAt) <= Duration.ofMinutes(alert.thresholdMin.toLong())

    /** How long to wait before the next look: the poll period, or less if the threshold comes first. */
    fun nextCheck(alert: ArrivalAlert, now: Instant, notBefore: Instant? = null): Duration {
        val untilDue = Duration.between(now, alert.estimatedAt.minus(Duration.ofMinutes(alert.thresholdMin.toLong())))
        val period = notBefore?.let { maxOf(POLL_PERIOD, Duration.between(now, it)) } ?: POLL_PERIOD
        return minOf(period, untilDue).coerceAtLeast(MIN_WAIT)
    }

    private fun tolerance(alert: ArrivalAlert, now: Instant): Duration {
        val left = Duration.between(now, alert.estimatedAt).coerceAtLeast(Duration.ZERO)
        return maxOf(MIN_TOLERANCE, left.multipliedBy(2).dividedBy(5))
    }

    private fun sameDestination(a: String?, b: String?): Boolean =
        a == null || b == null || a.trim().equals(b.trim(), ignoreCase = true)

    private fun Duration.coerceAtLeast(min: Duration) = if (this < min) min else this

    private val MIN_TOLERANCE: Duration = Duration.ofMinutes(3)
    private val MIN_WAIT: Duration = Duration.ofSeconds(1)
}
