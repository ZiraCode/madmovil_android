package com.ziracode.madmovil.data.dto

import kotlinx.serialization.Serializable

// Mirrors of madmovil_server src/types/emt-data.ts (StopDetail, Line),
// crtm-data.ts (CRTMLineSummary, schedule departures) and
// src/lib/connections.ts (StopConnectionsResult as served by /connections).

/** `data` of GET /stops/detail/:stopId (EMT). */
@Serializable
data class EmtStopDetailDto(
    val stopId: String,
    val name: String = "",
    val postalAddress: String? = null,
    val coordinates: LatLonDto? = null,
    val pmv: String? = null,
    val lines: List<EmtStopLineDto> = emptyList(),
)

@Serializable
data class EmtStopLineDto(
    val line: String = "",
    val label: String,
    val direction: String? = null,
    val maxFreq: String? = null,
    val minFreq: String? = null,
    val headerA: String? = null,
    val headerB: String? = null,
    val startTime: String? = null,
    val stopTime: String? = null,
    val dayType: String? = null,
)

/** `data` of GET /crtm/stops/schedule/:stopCode (window or date mode). */
@Serializable
data class CrtmScheduleDto(
    val stopCode: String,
    val stop: CrtmStopSummaryDto? = null,
    val date: String? = null,
    val windowMin: Int? = null,
    val count: Int = 0,
    val departures: List<StopDepartureDto> = emptyList(),
    val calendarFallback: Boolean = false,
    val noScheduleData: NoScheduleDataDto? = null,
)

@Serializable
data class StopDepartureDto(
    val line: String,
    val routeId: String? = null,
    val network: String? = null,
    val headsign: String? = null,
    val dir: Int? = null,
    val departureISO: String,
    val dayOffset: Int? = null,
    val time: String? = null,
    val stale: Boolean = false,
)

/** `data` of GET /connections/:source/:stopId. */
@Serializable
data class ConnectionsDto(
    val radiusM: Int = 0,
    val stops: List<ConnectionStopDto> = emptyList(),
    val transfers: TransfersDto = TransfersDto(),
    val degraded: List<String> = emptyList(),
)

@Serializable
data class ConnectionStopDto(
    val source: String,
    val id: String,
    val name: String = "",
    val municipality: String? = null,
    val distanceM: Double = 0.0,
    val networks: List<String> = emptyList(),
    val lines: List<String> = emptyList(),
)

@Serializable
data class TransfersDto(
    val count: Int = 0,
    val groups: List<TransferGroupDto> = emptyList(),
)

@Serializable
data class TransferGroupDto(
    val network: String,
    val distanceM: Double = 0.0,
    val lines: List<LineRefDto> = emptyList(),
)

/** Line reference shared by /connections and /search results. */
@Serializable
data class LineRefDto(
    val source: String? = null,
    val network: String? = null,
    val label: String,
    val id: String? = null,
    val name: String? = null,
    val color: String? = null,
    val textColor: String? = null,
    val noSchedule: Boolean = false,
)

/** `data` of GET /lines (EMT catalogue). */
@Serializable
data class EmtLinesDto(val count: Int = 0, val lines: List<EmtLineDto> = emptyList())

@Serializable
data class EmtLineDto(
    val lineId: String,
    val label: String,
    val nameA: String = "",
    val nameB: String = "",
    val group: String? = null,
    val color: String? = null,
)

/** `data` of GET /crtm/lines (CRTM catalogue). */
@Serializable
data class CrtmLinesDto(val count: Int = 0, val lines: List<CrtmLineSummaryDto> = emptyList())

@Serializable
data class CrtmLineSummaryDto(
    val label: String,
    val routeId: String,
    val name: String = "",
    val network: String,
    val municipality: String? = null,
    val url: String? = null,
    val color: String? = null,
    val textColor: String? = null,
    val noSchedule: Boolean = false,
)
