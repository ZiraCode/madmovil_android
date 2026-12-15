package com.ziracode.madmovil.data.dto

import kotlinx.serialization.Serializable

// Mirrors of madmovil_server/src/types/emt-data.ts (BusArrival) and
// crtm-data.ts (CRTMArrivalItem). Optional fields of the server types
// have defaults; unknown fields are ignored.

/** `data` of GET /stops/arrivals/:stopId (EMT). */
@Serializable
data class EmtArrivalsDto(
    val stopId: String,
    /** Grade of the stop: "total", "partial", "none" or null (no data). */
    val accessibility: String? = null,
    /** Date of the consortium's survey (YYYY-MM-DD). */
    val accessibilityAsOf: String? = null,
    val line: String? = null,
    val count: Int = 0,
    val arrivals: List<BusArrivalDto> = emptyList(),
)

@Serializable
data class BusArrivalDto(
    val line: String,
    val destination: String = "",
    val estimateArriveSec: Long,
    /** null = more than 45 minutes. */
    val arrivesInMin: Int? = null,
    val distanceM: Double? = null,
    val busId: Long? = null,
    val busPosition: LatLonDto? = null,
)

/** `data` of GET /crtm/stops/arrivals/:stopCode. */
@Serializable
data class CrtmArrivalsDto(
    val stopCode: String,
    val stop: CrtmStopSummaryDto? = null,
    val date: String? = null,
    val windowMin: Int? = null,
    val count: Int = 0,
    val departures: List<CrtmArrivalItemDto> = emptyList(),
    val realtime: RealtimeStatusDto = RealtimeStatusDto(available = false),
    val attribution: String? = null,
    val noScheduleData: NoScheduleDataDto? = null,
)

@Serializable
data class CrtmStopSummaryDto(
    val code: String,
    val name: String,
    val municipality: String? = null,
    val zone: String? = null,
    val accessibility: String? = null,
    val accessibilityAsOf: String? = null,
    /** Ids of the /fares single tickets valid here; empty = no data (always so in Cercanías). */
    val singleFares: List<String> = emptyList(),
)

@Serializable
data class RealtimeStatusDto(
    val available: Boolean,
    val source: String? = null,
    val feedTimestamp: String? = null,
)

@Serializable
data class NoScheduleDataDto(
    val networks: List<String> = emptyList(),
    val calendarEnd: String? = null,
)

@Serializable
data class CrtmArrivalItemDto(
    val line: String,
    val routeId: String? = null,
    val network: String? = null,
    val lineName: String? = null,
    val dest: String? = null,
    val dir: Int? = null,
    val scheduledISO: String? = null,
    /** The only field always present: the board is ordered by it. */
    val estimatedISO: String,
    val arrivesInMin: Int = 0,
    val dayOffset: Int? = null,
    val time: String? = null,
    val realtime: Boolean = false,
    val added: Boolean = false,
    val canceled: Boolean = false,
    val stale: Boolean = false,
    val delaySec: Int? = null,
    val platform: String? = null,
    val accessible: Boolean? = null,
    val trainId: String? = null,
    val trainStatus: String? = null,
    val trainPosition: LatLonDto? = null,
    val tripId: String? = null,
    val vehicle: String? = null,
)
