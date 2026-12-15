package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.data.dto.ConnectionsDto
import com.ziracode.madmovil.data.dto.CrtmArrivalsDto
import com.ziracode.madmovil.data.dto.CrtmNearbyDto
import com.ziracode.madmovil.data.dto.CrtmScheduleDto
import com.ziracode.madmovil.data.dto.EmtArrivalsDto
import com.ziracode.madmovil.data.dto.EmtStopDetailDto
import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.CrtmStopLabels
import com.ziracode.madmovil.domain.EmtStopInfo
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.domain.StopConnections
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.StopSchedule
import java.time.Instant
import java.time.LocalDate

/** What part of a CRTM stop's timetable to ask for. */
sealed class ScheduleRange {
    /** The next [minutes] from now (max 360). */
    data class Window(val minutes: Int = 120) : ScheduleRange()

    /** A whole day, today to today + 14 (Madrid). */
    data class Day(val date: LocalDate) : ScheduleRange()
}

/** Stop data. One board = one call: the server already joins every line of the stop. */
class StopsRepository(private val api: ApiClient) {

    suspend fun board(stop: StopRef): ApiResult<Board> = when (stop) {
        is StopRef.Emt -> api.get(listOf("stops", "arrivals", stop.code), EmtArrivalsDto.serializer())
            .map { data, message, time -> ArrivalMapper.emtBoard(data, message, time) }
        is StopRef.Crtm -> api.get(listOf("crtm", "stops", "arrivals", stop.code), CrtmArrivalsDto.serializer())
            .map { data, message, time -> ArrivalMapper.crtmBoard(data, message, time) }
    }

    /** EMT stop name, address and lines with frequencies. */
    suspend fun emtInfo(stop: StopRef.Emt): ApiResult<EmtStopInfo> =
        api.get(listOf("stops", "detail", stop.code), EmtStopDetailDto.serializer())
            .map { data, _, _ -> StopMapper.emtStopInfo(data) }

    /** Where the stop is, for its map: EMT from its detail, CRTM by exact code search. Null if unknown. */
    suspend fun position(stop: StopRef): LatLon? = when (stop) {
        is StopRef.Emt -> (emtInfo(stop) as? ApiResult.Success)?.data?.position
        is StopRef.Crtm -> (
            api.get(
                listOf("crtm", "stops", "search"),
                CrtmNearbyDto.serializer(),
                mapOf("stopId" to stop.code, "limit" to "1"),
            ) as? ApiResult.Success
            )?.data?.stops?.firstOrNull { it.code == stop.code }
            ?.let { if (it.lat != null && it.lon != null) LatLon(it.lat, it.lon) else null }
    }

    /** Labels of the lines that serve a CRTM stop and its town (exact code search, cached by the CDN). */
    suspend fun crtmLabels(stop: StopRef.Crtm): ApiResult<CrtmStopLabels> =
        api.get(
            listOf("crtm", "stops", "search"),
            CrtmNearbyDto.serializer(),
            mapOf("stopId" to stop.code, "limit" to "1"),
        ).map { data, _, _ ->
            val found = data.stops.firstOrNull { it.code == stop.code }
            CrtmStopLabels(found?.lines.orEmpty(), found?.municipality)
        }

    /** Timetable of a CRTM stop. */
    suspend fun schedule(stop: StopRef.Crtm, range: ScheduleRange): ApiResult<StopSchedule> {
        val query = when (range) {
            is ScheduleRange.Window -> mapOf("window" to range.minutes.toString())
            is ScheduleRange.Day -> mapOf("date" to range.date.toString())
        }
        return api.get(listOf("crtm", "stops", "schedule", stop.code), CrtmScheduleDto.serializer(), query)
            .map { data, message, _ -> StopMapper.schedule(data, message) }
    }

    /** Lines and stops within walking distance (300 m, as the web). */
    suspend fun connections(stop: StopRef): ApiResult<StopConnections> {
        val source = if (stop is StopRef.Emt) "emt" else "crtm"
        return api.get(listOf("connections", source, stop.code), ConnectionsDto.serializer())
            .map { data, _, _ -> StopMapper.connections(data) }
    }
}

internal inline fun <T, R> ApiResult<T>.map(
    transform: (T, String, Instant) -> R,
): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(data, message, serverTime), message, serverTime)
    is ApiResult.Failure -> this
}
