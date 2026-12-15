package com.ziracode.madmovil.data.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

// Mirrors of the line endpoints (EMT and CRTM). Coordinates
// are kept as raw JSON and read by LineMapper (GeoJSON [lon, lat]).

/** `data` of GET /lines/route/:label (EMT, GeoJSON). */
@Serializable
data class EmtRouteDto(
    val label: String,
    val lineId: String? = null,
    val nameA: String = "",
    val nameB: String = "",
    val itinerary: EmtItineraryDto = EmtItineraryDto(),
    val stops: EmtRouteStopsDto = EmtRouteStopsDto(),
)

/** The drawn route per direction, same toA/toB split as the stops. */
@Serializable
data class EmtItineraryDto(
    val toA: LineFeatureCollectionDto = LineFeatureCollectionDto(),
    val toB: LineFeatureCollectionDto = LineFeatureCollectionDto(),
)

@Serializable
data class LineFeatureCollectionDto(val features: List<LineFeatureDto> = emptyList())

@Serializable
data class LineFeatureDto(val geometry: GeometryDto? = null)

/** LineString or MultiLineString; anything else is ignored. */
@Serializable
data class GeometryDto(val type: String = "", val coordinates: JsonArray? = null)

@Serializable
data class EmtRouteStopsDto(
    val toA: FeatureCollectionDto = FeatureCollectionDto(),
    val toB: FeatureCollectionDto = FeatureCollectionDto(),
)

@Serializable
data class FeatureCollectionDto(val features: List<PointFeatureDto> = emptyList())

@Serializable
data class PointFeatureDto(
    val properties: StopPropertiesDto = StopPropertiesDto(),
    val geometry: PointGeometryDto? = null,
)

@Serializable
data class StopPropertiesDto(val stopNum: Long? = null, val stopName: String? = null)

@Serializable
data class PointGeometryDto(val coordinates: JsonArray? = null)

/** `data` of GET /lines/timetable/:label (EMT). */
@Serializable
data class EmtTimetableDto(
    val lineId: String? = null,
    val schedules: Map<String, List<EmtDirectionTimesDto>> = emptyMap(),
)

@Serializable
data class EmtDirectionTimesDto(
    val StartTime: String? = null,
    val StopTime: String? = null,
    val MinimunFrequency: String? = null,
    val MaximumFrequency: String? = null,
)

/** `data` of GET /lines/incidents/:label (EMT). */
@Serializable
data class EmtIncidentsDto(val count: Int = 0, val incidents: List<EmtIncidentDto> = emptyList())

@Serializable
data class EmtIncidentDto(
    val id: String? = null,
    val title: String? = null,
    val description: String = "",
    val lines: List<String> = emptyList(),
    val startsAt: String? = null,
    val endsAt: String? = null,
    val documentUrl: String? = null,
)

/** `data` of GET /crtm/lines/detail/:id. */
@Serializable
data class CrtmLineDetailDto(val count: Int = 0, val lines: List<CrtmLineDto> = emptyList())

@Serializable
data class CrtmLineDto(
    val label: String,
    val routeId: String,
    val name: String = "",
    val network: String,
    /**
     * Catalogue mode: `true` in /crtm/lines, an object (calendarEnd,
     * feedVersions) in detail and timetable. Read with [hasNoSchedule].
     */
    val noSchedule: JsonElement? = null,
    val directions: List<CrtmDirectionDto> = emptyList(),
) {
    /** Present and not `false`. */
    val hasNoSchedule: Boolean
        get() = when (val v = noSchedule) {
            null, JsonNull -> false
            is JsonPrimitive -> v.booleanOrNull ?: true
            else -> true
        }
}

@Serializable
data class CrtmDirectionDto(
    val id: Int,
    val headsign: String = "",
    val stops: List<CrtmLineStopDto> = emptyList(),
)

@Serializable
data class CrtmLineStopDto(val code: String, val name: String = "", val lat: Double? = null, val lon: Double? = null)

/** `data` of GET /crtm/lines/route/:routeId (simplified GTFS shapes). */
@Serializable
data class CrtmLineRouteDto(
    val routeId: String,
    val directions: List<CrtmRouteDirectionDto> = emptyList(),
)

/** [id] matches the direction ids of /crtm/lines/detail. */
@Serializable
data class CrtmRouteDirectionDto(val id: Int, val geometry: GeometryDto? = null)

/** `data` of GET /crtm/lines/timetable/:id. */
@Serializable
data class CrtmLineTimetableDto(val count: Int = 0, val lines: List<CrtmTimetableLineDto> = emptyList())

@Serializable
data class CrtmTimetableLineDto(
    val routeId: String,
    val directions: List<CrtmTimetableDirectionDto> = emptyList(),
    /** Catalogue networks with frequencies.txt (metro): approximate headways, never a timetable. */
    val indicativeFreq: CrtmIndicativeFreqDto? = null,
)

@Serializable
data class CrtmIndicativeFreqDto(
    val feedVersions: List<String> = emptyList(),
    val directions: List<CrtmFreqDirectionDto> = emptyList(),
)

@Serializable
data class CrtmFreqDirectionDto(
    val id: Int,
    val headsign: String? = null,
    val patterns: List<CrtmFreqPatternDto> = emptyList(),
)

/** [days] = Monday..Sunday, 1 = runs. */
@Serializable
data class CrtmFreqPatternDto(
    val days: List<Int> = emptyList(),
    val bands: List<CrtmFreqBandDto> = emptyList(),
)

/** GTFS HH:MM, may pass 24:00 (after midnight of the service day). */
@Serializable
data class CrtmFreqBandDto(val from: String = "", val to: String = "", val headwayMin: Int = 0)

@Serializable
data class CrtmTimetableDirectionDto(
    val id: Int,
    val headsign: String = "",
    val first: String? = null,
    val last: String? = null,
    val trips: Int = 0,
)

/** `data` of GET /crtm/lines/incidents/:id. */
@Serializable
data class CrtmIncidentsDto(
    val count: Int = 0,
    val incidentsAvailable: Boolean = true,
    val incidents: List<CrtmIncidentDto> = emptyList(),
    val attribution: String? = null,
)

@Serializable
data class CrtmIncidentDto(
    val label: String? = null,
    val routeId: String? = null,
    val description: String = "",
    val affectedStops: List<CrtmAffectedStopDto> = emptyList(),
)

@Serializable
data class CrtmAffectedStopDto(val name: String = "", val stopCode: String? = null)
