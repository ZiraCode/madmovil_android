package com.ziracode.madmovil.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

data class LatLon(val latitude: Double, val longitude: Double)

/**
 * One row of an arrivals board, the same shape for EMT and CRTM so the stop
 * screen, the widget and the arrival alert share it.
 */
data class Arrival(
    val line: String,
    val network: Network,
    val destination: String?,
    /** Always present: the board is ordered by it. */
    val estimatedAt: Instant,
    val scheduledAt: Instant? = null,
    /** false = timetable time, shown as "Scheduled". */
    val realtime: Boolean,
    /** EMT only: the bus is more than 45 minutes away (the API sends no minutes). */
    val beyondHorizon: Boolean = false,
    val canceled: Boolean = false,
    /** Extra train injected by the Renfe real-time feed. */
    val added: Boolean = false,
    /** Served from an expired timetable calendar. */
    val stale: Boolean = false,
    val delaySec: Int? = null,
    val platform: String? = null,
    val accessible: Boolean? = null,
    val vehiclePosition: LatLon? = null,
) {
    /** Whole minutes left, never negative (a vehicle that is due shows 0). */
    fun minutesUntil(now: Instant): Long =
        Duration.between(now, estimatedAt).seconds.coerceAtLeast(0) / 60
}

/** Arrivals board of a stop as the API returned it. */
data class Board(
    val stop: StopRef,
    /** Name from the API (CRTM); EMT arrivals do not carry it. */
    val stopName: String?,
    val arrivals: List<Arrival>,
    /** false = the real-time source has nothing for this stop: times are scheduled. */
    val realtimeAvailable: Boolean,
    /** The stop belongs to a network without timetables (metro today). */
    val noScheduleData: Boolean,
    val attribution: String?,
    /** User-facing message of the API (Spanish). */
    val message: String,
    /** When the API produced the board. */
    val fetchedAt: Instant,
    /** Fare zone of a CRTM stop ("A", "B1"...); EMT boards and Cercanías do not carry it. */
    val zone: String? = null,
    /** Municipality of a CRTM stop. */
    val municipality: String? = null,
    /** Accessibility grade of the stop from the consortium's survey; null = no data. */
    val accessibility: Accessibility? = null,
    /** When the consortium surveyed it. */
    val accessibilityAsOf: LocalDate? = null,
    /** CRTM: ids of the single tickets valid at the stop (see [Fares.forStop]); empty = no data. */
    val singleFares: List<String> = emptyList(),
)

/**
 * Accessibility grade of a stop or station as the transport consortium (CRTM)
 * rates it. For bus stops it describes the stop (kerb, platform), not the buses.
 */
enum class Accessibility {
    TOTAL,
    PARTIAL,
    NONE,
    ;

    companion object {
        /** API value → grade; null for no data or an unknown value (never guessed). */
        fun fromApi(value: String?): Accessibility? = when (value) {
            "total" -> TOTAL
            "partial" -> PARTIAL
            "none" -> NONE
            else -> null
        }
    }
}
