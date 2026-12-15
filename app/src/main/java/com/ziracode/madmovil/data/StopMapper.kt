package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.dto.ConnectionsDto
import com.ziracode.madmovil.data.dto.CrtmLineSummaryDto
import com.ziracode.madmovil.data.dto.CrtmLinesDto
import com.ziracode.madmovil.data.dto.CrtmScheduleDto
import com.ziracode.madmovil.data.dto.EmtLinesDto
import com.ziracode.madmovil.data.dto.EmtStopDetailDto
import com.ziracode.madmovil.domain.CrtmStopLine
import com.ziracode.madmovil.domain.DayType
import com.ziracode.madmovil.domain.EmtStopInfo
import com.ziracode.madmovil.domain.EmtStopLine
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.NearbyStop
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.ScheduledDeparture
import com.ziracode.madmovil.domain.StopConnections
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.StopSchedule
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt

/** Stop detail, timetable, transfers and line catalogues → domain. Pure: tested on the JVM. */
object StopMapper {

    fun emtStopInfo(dto: EmtStopDetailDto): EmtStopInfo = EmtStopInfo(
        stopId = dto.stopId,
        name = dto.name.ifBlank { dto.stopId },
        address = dto.postalAddress?.ifBlank { null },
        position = dto.coordinates?.let { LatLon(it.latitude, it.longitude) },
        // The API may repeat a line (one entry per direction or day type): one row per label.
        lines = dto.lines.distinctBy { it.label }.map { line ->
            EmtStopLine(
                label = line.label,
                headsign = (if (line.direction == "A") line.headerA else line.headerB).orEmpty(),
                minFreqMin = line.minFreq?.trim()?.toIntOrNull(),
                maxFreqMin = line.maxFreq?.trim()?.toIntOrNull(),
                startTime = line.startTime?.ifBlank { null },
                stopTime = line.stopTime?.ifBlank { null },
                dayType = DayType.fromEmt(line.dayType),
            )
        },
    )

    /**
     * Labels of a CRTM stop → catalogue lines, as the web's stop page does:
     * a unique label wins; otherwise the network we know (station code, or the
     * board for that label), then the stop's town. No single match → no routeId.
     * [labels] already holds the stop's list and the board's, in order.
     */
    fun crtmStopLines(
        stopCode: String,
        labels: List<String>,
        municipality: String?,
        boardNetworks: Map<String, Network>,
        catalog: List<CrtmLineSummaryDto>,
    ): List<CrtmStopLine> {
        val stopNetwork = Network.fromCrtmStopCode(stopCode)
        val town = municipality.trimmedTown()
        val byLabel = catalog.groupBy { it.label }
        return labels.map { label ->
            val known = boardNetworks[label]?.takeIf { it != Network.UNKNOWN }
                ?: stopNetwork.takeIf { it != Network.UNKNOWN }
            var candidates = byLabel[label].orEmpty()
            // A known network is trusted: metro 3 missing from the catalogue is not an urban 3.
            if (known != null) candidates = candidates.filter { Network.fromApi(it.network) == known }
            if (candidates.size > 1 && town != null) {
                candidates.filter { it.municipality.trimmedTown() == town }.takeIf { it.isNotEmpty() }?.let { candidates = it }
            }
            val chosen = candidates.singleOrNull()
            CrtmStopLine(
                label = label,
                // Unresolved but all candidates share a network: the chip still gets its tone.
                network = known
                    ?: candidates.map { Network.fromApi(it.network) }.distinct().singleOrNull()
                    ?: Network.UNKNOWN,
                routeId = chosen?.routeId,
                name = chosen?.name?.ifBlank { null },
                noSchedule = chosen?.noSchedule == true,
            )
        }
    }

    private fun String?.trimmedTown(): String? =
        this?.replace(Regex("\\s+"), " ")?.trim()?.lowercase()?.ifEmpty { null }

    fun schedule(dto: CrtmScheduleDto, message: String): StopSchedule {
        val stopNetwork = Network.fromCrtmStopCode(dto.stopCode)
        return StopSchedule(
            stopName = dto.stop?.name,
            date = dto.date?.let(::parseDate),
            windowMin = dto.windowMin,
            departures = dto.departures.mapNotNull { dep ->
                val at = ArrivalMapper.parseInstant(dep.departureISO) ?: return@mapNotNull null
                ScheduledDeparture(
                    line = dep.line,
                    network = networkOf(dep.network, dep.routeId, stopNetwork),
                    headsign = dep.headsign?.ifBlank { null },
                    departureAt = at,
                    stale = dep.stale,
                )
            }.sortedBy { it.departureAt },
            noScheduleData = dto.noScheduleData != null,
            calendarFallback = dto.calendarFallback,
            message = message,
        )
    }

    // The API also groups the lines by network (`transfers`); the app shows them on each nearby stop.
    fun connections(dto: ConnectionsDto): StopConnections = StopConnections(
        stops = dto.stops.map { stop ->
            NearbyStop(
                stop = if (stop.source == "emt") StopRef.Emt(stop.id) else StopRef.Crtm(stop.id),
                name = stop.name.ifBlank { stop.id },
                distanceM = stop.distanceM.roundToInt(),
                networks = stop.networks.map(Network::fromApi),
                lines = stop.lines,
            )
        },
        degraded = dto.degraded.isNotEmpty(),
    )

    fun palette(emt: EmtLinesDto?, crtm: CrtmLinesDto?): LinePalette = LinePalette.build(
        emtLines = emt?.lines.orEmpty().map { LinePalette.EmtLine(it.label, it.color) },
        crtmLines = crtm?.lines.orEmpty().map {
            LinePalette.CrtmLine(Network.fromApi(it.network), it.label, it.color)
        },
    )

    private fun networkOf(network: String?, routeId: String?, fallback: Network): Network =
        Network.fromApi(network).orElse(Network.fromRouteId(routeId)).orElse(fallback)

    private fun Network.orElse(other: Network) = if (this == Network.UNKNOWN) other else this

    private fun parseDate(value: String): LocalDate? = try {
        LocalDate.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }
}
