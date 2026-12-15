package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.dto.CrtmArrivalItemDto
import com.ziracode.madmovil.data.dto.CrtmArrivalsDto
import com.ziracode.madmovil.data.dto.EmtArrivalsDto
import com.ziracode.madmovil.data.dto.LatLonDto
import com.ziracode.madmovil.domain.Accessibility
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** API arrivals (EMT and CRTM) → the unified [Board]. Pure: tested on the JVM. */
object ArrivalMapper {

    /** EMT answers 888888 or 999999 seconds when it has no estimate. */
    private const val EMT_SENTINEL_SEC = 86_400L

    /**
     * EMT gives seconds to arrival, relative to when the server answered
     * ([serverTime], the envelope timestamp).
     */
    fun emtBoard(dto: EmtArrivalsDto, message: String, serverTime: Instant): Board {
        val arrivals = dto.arrivals.map { bus ->
            Arrival(
                line = bus.line,
                network = Network.EMT,
                destination = bus.destination.ifBlank { null },
                estimatedAt = serverTime.plusSeconds(bus.estimateArriveSec.coerceAtLeast(0)),
                realtime = true,
                // EMT sentinels (888888, 999999 s) mean "no estimate": never a time days away.
                beyondHorizon = bus.arrivesInMin == null || bus.estimateArriveSec >= EMT_SENTINEL_SEC,
                vehiclePosition = bus.busPosition?.toDomain(),
            )
        }
        return Board(
            stop = StopRef.Emt(dto.stopId),
            stopName = null,
            arrivals = arrivals.sortedBy { it.estimatedAt },
            realtimeAvailable = true,
            noScheduleData = false,
            attribution = null,
            message = message,
            fetchedAt = serverTime,
            accessibility = Accessibility.fromApi(dto.accessibility),
            accessibilityAsOf = parseDate(dto.accessibilityAsOf),
        )
    }

    fun crtmBoard(dto: CrtmArrivalsDto, message: String, serverTime: Instant): Board {
        val stopNetwork = Network.fromCrtmStopCode(dto.stopCode)
        val arrivals = dto.departures.mapNotNull { item -> crtmArrival(item, stopNetwork) }
        return Board(
            stop = StopRef.Crtm(dto.stopCode),
            stopName = dto.stop?.name,
            arrivals = arrivals.sortedBy { it.estimatedAt },
            realtimeAvailable = dto.realtime.available,
            noScheduleData = dto.noScheduleData != null,
            attribution = dto.attribution,
            message = message,
            fetchedAt = serverTime,
            zone = dto.stop?.zone?.trim()?.ifEmpty { null },
            municipality = dto.stop?.municipality?.trim()?.ifEmpty { null },
            accessibility = Accessibility.fromApi(dto.stop?.accessibility),
            accessibilityAsOf = parseDate(dto.stop?.accessibilityAsOf),
            singleFares = dto.stop?.singleFares.orEmpty().filter { it.isNotBlank() }.distinct(),
        )
    }

    /** null if the item has no valid estimated time (never expected: it is the sort key). */
    private fun crtmArrival(item: CrtmArrivalItemDto, stopNetwork: Network): Arrival? {
        val estimated = parseInstant(item.estimatedISO) ?: return null
        val network = Network.fromApi(item.network)
            .takeIf { it != Network.UNKNOWN }
            ?: Network.fromRouteId(item.routeId).takeIf { it != Network.UNKNOWN }
            ?: stopNetwork
        return Arrival(
            line = item.line,
            network = network,
            destination = item.dest?.ifBlank { null },
            estimatedAt = estimated,
            scheduledAt = item.scheduledISO?.let(::parseInstant),
            realtime = item.realtime,
            canceled = item.canceled,
            added = item.added,
            stale = item.stale,
            delaySec = item.delaySec,
            platform = item.platform?.ifBlank { null },
            accessible = item.accessible,
            vehiclePosition = item.trainPosition?.toDomain(),
        )
    }

    fun parseInstant(iso: String?): Instant? =
        try {
            iso?.let(Instant::parse)
        } catch (_: DateTimeParseException) {
            null
        }

    private fun parseDate(iso: String?): LocalDate? =
        try {
            iso?.let(LocalDate::parse)
        } catch (_: DateTimeParseException) {
            null
        }

    private fun LatLonDto.toDomain() = LatLon(latitude, longitude)
}
