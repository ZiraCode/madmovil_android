package com.ziracode.madmovil.domain

import java.time.Instant
import java.time.LocalDate

/** A line serving an EMT stop, with its frequency and service hours there. */
data class EmtStopLine(
    val label: String,
    /** Where the bus goes from this stop (headerA or headerB by direction). */
    val headsign: String,
    val minFreqMin: Int?,
    val maxFreqMin: Int?,
    val startTime: String?,
    val stopTime: String?,
    val dayType: DayType,
)

enum class DayType {
    WEEKDAY, SATURDAY, HOLIDAY, UNKNOWN;

    companion object {
        /** EMT codes: LA weekday, SA Saturday, FE Sunday/holiday. */
        fun fromEmt(code: String?): DayType = when (code) {
            "LA" -> WEEKDAY
            "SA" -> SATURDAY
            "FE" -> HOLIDAY
            else -> UNKNOWN
        }
    }
}

/** EMT stop detail: name, address and its lines (one entry per line). */
data class EmtStopInfo(
    val stopId: String,
    val name: String,
    val address: String?,
    val position: LatLon?,
    val lines: List<EmtStopLine>,
)

/** One timetable departure of a CRTM stop. */
data class ScheduledDeparture(
    val line: String,
    val network: Network,
    val headsign: String?,
    val departureAt: Instant,
    /** Served from an expired timetable calendar. */
    val stale: Boolean,
)

/** Timetable of a CRTM stop: a time window from now, or a whole day. */
data class StopSchedule(
    val stopName: String?,
    val date: LocalDate?,
    /** null in whole-day mode. */
    val windowMin: Int?,
    val departures: List<ScheduledDeparture>,
    /** The stop's network has no published timetables (metro today). */
    val noScheduleData: Boolean,
    /** Some departures come from an expired calendar. */
    val calendarFallback: Boolean,
    val message: String,
)

/**
 * A line serving a CRTM stop, resolved against the CRTM catalogue. [routeId]
 * is null when the label matches no single line (then it cannot be opened).
 */
data class CrtmStopLine(
    val label: String,
    val network: Network,
    val routeId: String?,
    /** Catalogue name ("MADRID (Av. de América) - TORREJÓN - ALCALÁ - MECO"), if resolved. */
    val name: String?,
    /** The line's network publishes no timetables (metro today). */
    val noSchedule: Boolean,
)

/** What /crtm/stops/search says of one stop: the labels of its lines and its town. */
data class CrtmStopLabels(val lines: List<String>, val municipality: String?)

/** Small rules about the lines of a stop. Pure: tested on the JVM. */
object StopLines {

    /** Numbers first in numeric order, then the rest (N202, C4a, ML1) alphabetically. */
    val ORDER: Comparator<String> =
        compareBy<String>({ it.toIntOrNull() == null }, { it.toIntOrNull() ?: 0 }, { it })

    private val NIGHT = Regex("^N\\d+[A-Z]?$")

    /** CRTM and EMT night buses: N1…N28 (EMT), N201…N906 (interurban). */
    fun isNight(label: String): Boolean = NIGHT.matches(label)

    /** First departure of each line at or after [now]. */
    fun nextByLine(departures: List<ScheduledDeparture>, now: Instant): Map<String, ScheduledDeparture> =
        departures.asSequence()
            .filter { !it.departureAt.isBefore(now) }
            .sortedBy { it.departureAt }
            .groupBy { it.line }
            .mapValues { it.value.first() }

    /** Every label once, in [ORDER]: the stop's own list plus whatever the board shows. */
    fun union(vararg lists: List<String>): List<String> =
        lists.asSequence().flatten().filter { it.isNotBlank() }.distinct().sortedWith(ORDER).toList()
}

/** A stop within walking distance. */
data class NearbyStop(
    val stop: StopRef,
    val name: String,
    val distanceM: Int,
    val networks: List<Network>,
    val lines: List<String>,
)

/** Walking transfers around a stop (/connections). */
data class StopConnections(
    val stops: List<NearbyStop>,
    /** A data family (EMT or CRTM) was down: results may be incomplete. */
    val degraded: Boolean,
)
