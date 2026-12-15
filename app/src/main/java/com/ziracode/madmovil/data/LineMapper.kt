package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.dto.CrtmIncidentsDto
import com.ziracode.madmovil.data.dto.CrtmLineDto
import com.ziracode.madmovil.data.dto.CrtmLineRouteDto
import com.ziracode.madmovil.data.dto.CrtmLineTimetableDto
import com.ziracode.madmovil.data.dto.EmtDirectionTimesDto
import com.ziracode.madmovil.data.dto.EmtIncidentsDto
import com.ziracode.madmovil.data.dto.EmtRouteDto
import com.ziracode.madmovil.data.dto.EmtTimetableDto
import com.ziracode.madmovil.data.dto.FeatureCollectionDto
import com.ziracode.madmovil.data.dto.GeometryDto
import com.ziracode.madmovil.data.dto.LineFeatureCollectionDto
import com.ziracode.madmovil.domain.DayType
import com.ziracode.madmovil.domain.FrequencyPattern
import com.ziracode.madmovil.domain.Frequencies
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.domain.LineDirection
import com.ziracode.madmovil.domain.LineIncident
import com.ziracode.madmovil.domain.LineInfo
import com.ziracode.madmovil.domain.LineStop
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.ServiceSpan
import com.ziracode.madmovil.domain.StopRef
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Line endpoints → [LineInfo]. Pure: tested on the JVM. */
object LineMapper {

    /**
     * EMT: route stops come as `toA` (towards nameA) and `toB`; the
     * timetable lists per day type [0] = nameA→nameB and [1] = nameB→nameA
     * (the web's reading).
     */
    fun emt(route: EmtRouteDto, timetable: EmtTimetableDto?, incidents: EmtIncidentsDto?): LineInfo {
        fun spans(index: Int): List<ServiceSpan> = DAY_KEYS.mapNotNull { (key, dayType) ->
            timetable?.schedules?.get(key)?.getOrNull(index)?.let { emtSpan(it, dayType) }
        }
        val directions = listOf(
            LineDirection(route.nameA, emtStops(route.stops.toA), spans(1), paths(route.itinerary.toA)),
            LineDirection(route.nameB, emtStops(route.stops.toB), spans(0), paths(route.itinerary.toB)),
        ).filter { it.stops.isNotEmpty() }
        return LineInfo(
            network = Network.EMT,
            label = route.label,
            routeId = null,
            name = listOf(route.nameA, route.nameB).filter { it.isNotBlank() }.joinToString(" – "),
            directions = directions,
            incidents = incidents?.incidents.orEmpty()
                .filter { it.lines.isEmpty() || route.label in it.lines }
                .map {
                    LineIncident(
                        title = it.title,
                        description = stripHtml(it.description),
                        startsAt = ArrivalMapper.parseInstant(it.startsAt),
                        endsAt = ArrivalMapper.parseInstant(it.endsAt),
                        url = it.documentUrl,
                    )
                },
        )
    }

    fun crtm(
        line: CrtmLineDto,
        timetable: CrtmLineTimetableDto?,
        incidents: CrtmIncidentsDto?,
        route: CrtmLineRouteDto? = null,
    ): LineInfo {
        val timetableLine = timetable?.lines?.firstOrNull { it.routeId == line.routeId }
        val times = timetableLine?.directions.orEmpty()
        val freq = timetableLine?.indicativeFreq
        fun frequencies(id: Int): List<FrequencyPattern> =
            freq?.directions?.firstOrNull { it.id == id }?.patterns.orEmpty()
                .mapNotNull { p -> Frequencies.pattern(p.days, p.bands.map { Triple(it.from, it.to, it.headwayMin) }) }
                .sortedBy { it.days.first() }
        val shapes = route?.takeIf { it.routeId == line.routeId }?.directions.orEmpty()
        return LineInfo(
            network = Network.fromApi(line.network).let { if (it == Network.UNKNOWN) Network.fromRouteId(line.routeId) else it },
            label = line.label,
            routeId = line.routeId,
            name = line.name.ifBlank { line.label },
            directions = line.directions.sortedBy { it.id }.map { dir ->
                val t = times.firstOrNull { it.id == dir.id }
                LineDirection(
                    headsign = dir.headsign,
                    stops = dir.stops.map {
                        LineStop(
                            StopRef.Crtm(it.code),
                            it.name.ifBlank { it.code },
                            if (it.lat != null && it.lon != null) LatLon(it.lat, it.lon) else null,
                        )
                    },
                    spans = if (t != null && (t.first != null || t.last != null)) {
                        listOf(ServiceSpan(DayType.UNKNOWN, t.first, t.last, null, null))
                    } else {
                        emptyList()
                    },
                    path = shapes.firstOrNull { it.id == dir.id }?.geometry?.let(::path).orEmpty(),
                    frequencies = frequencies(dir.id),
                )
            }.filter { it.stops.isNotEmpty() },
            incidents = incidents?.takeIf { it.incidentsAvailable }?.incidents.orEmpty()
                .filter { it.routeId == null || it.routeId == line.routeId }
                .map { LineIncident(title = null, description = it.description) },
            noSchedule = line.hasNoSchedule,
            attribution = incidents?.attribution,
            frequencyFeed = freq?.feedVersions?.maxOrNull(),
        )
    }

    private fun paths(collection: LineFeatureCollectionDto): List<List<LatLon>> =
        collection.features.flatMap { f -> f.geometry?.let(::path).orEmpty() }

    /**
     * GeoJSON LineString / MultiLineString → pieces of polyline ([lon, lat]
     * pairs). Broken points are skipped; pieces under two points dropped.
     */
    fun path(geometry: GeometryDto): List<List<LatLon>> {
        val coords = geometry.coordinates ?: return emptyList()
        val pieces = when (geometry.type) {
            "LineString" -> listOf(coords)
            "MultiLineString" -> coords.mapNotNull { it as? JsonArray }
            else -> emptyList()
        }
        return pieces.map { piece -> piece.mapNotNull(::point) }.filter { it.size >= 2 }
    }

    private fun point(element: JsonElement): LatLon? {
        val pair = element as? JsonArray ?: return null
        if (pair.size < 2) return null
        val lon = (pair[0] as? JsonPrimitive)?.doubleOrNull ?: return null
        val lat = (pair[1] as? JsonPrimitive)?.doubleOrNull ?: return null
        return LatLon(lat, lon)
    }

    private fun emtStops(collection: FeatureCollectionDto): List<LineStop> = collection.features.mapNotNull { f ->
        val num = f.properties.stopNum ?: return@mapNotNull null
        val coords = f.geometry?.coordinates
        val position = if (coords != null && coords.size >= 2) {
            val lon = coords[0].jsonPrimitive.doubleOrNull
            val lat = coords[1].jsonPrimitive.doubleOrNull
            if (lat != null && lon != null) LatLon(lat, lon) else null
        } else {
            null
        }
        LineStop(StopRef.Emt(num.toString()), f.properties.stopName?.ifBlank { null } ?: num.toString(), position)
    }

    private fun emtSpan(dto: EmtDirectionTimesDto, dayType: DayType) = ServiceSpan(
        dayType = dayType,
        first = dto.StartTime?.ifBlank { null },
        last = dto.StopTime?.ifBlank { null },
        minFreqMin = dto.MinimunFrequency?.trim()?.toIntOrNull(),
        maxFreqMin = dto.MaximumFrequency?.trim()?.toIntOrNull(),
    )

    /** EMT descriptions carry HTML (paragraphs, a logo): plain text only. */
    fun stripHtml(html: String): String = html
        .replace(Regex("(?i)<br\\s*/?>|</p>"), "\n")
        .replace(Regex("<[^>]*>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'")
        .lines().joinToString("\n") { it.trim() }
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    private val DAY_KEYS = listOf("laboral" to DayType.WEEKDAY, "sabado" to DayType.SATURDAY, "festivo" to DayType.HOLIDAY)
}
