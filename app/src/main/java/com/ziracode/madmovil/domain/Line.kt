package com.ziracode.madmovil.domain

/** A stop along a line, in order. */
data class LineStop(val stop: StopRef, val name: String, val position: LatLon?)

/** Service span of a direction for one day type, e.g. weekdays 06:30–23:15 every 11–20 min. */
data class ServiceSpan(
    val dayType: DayType,
    val first: String?,
    val last: String?,
    val minFreqMin: Int?,
    val maxFreqMin: Int?,
)

/**
 * One direction of a line: where it goes, its stops, when it runs and its
 * drawn route ([path]: pieces of polyline; empty when the API has none).
 */
data class LineDirection(
    val headsign: String,
    val stops: List<LineStop>,
    val spans: List<ServiceSpan>,
    val path: List<List<LatLon>> = emptyList(),
    /** Approximate headways (metro without timetables), Monday patterns first. */
    val frequencies: List<FrequencyPattern> = emptyList(),
)

/** A notice affecting the line (works, diversions, suppressed stops). */
data class LineIncident(
    val title: String?,
    val description: String,
    val startsAt: java.time.Instant? = null,
    val endsAt: java.time.Instant? = null,
    val url: String? = null,
)

/** Everything the line screen shows. */
data class LineInfo(
    val network: Network,
    val label: String,
    /** CRTM routeId; null for EMT (keyed by label). */
    val routeId: String?,
    val name: String,
    val directions: List<LineDirection>,
    val incidents: List<LineIncident>,
    /** Network in catalogue mode: no official timetables. */
    val noSchedule: Boolean = false,
    val attribution: String? = null,
    /** Feed version (YYYYMMDD) the [LineDirection.frequencies] come from. */
    val frequencyFeed: String? = null,
)
