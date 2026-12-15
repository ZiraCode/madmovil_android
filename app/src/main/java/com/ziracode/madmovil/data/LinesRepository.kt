package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.data.dto.CrtmIncidentsDto
import com.ziracode.madmovil.data.dto.CrtmLineDetailDto
import com.ziracode.madmovil.data.dto.CrtmLineRouteDto
import com.ziracode.madmovil.data.dto.CrtmLineTimetableDto
import com.ziracode.madmovil.data.dto.EmtIncidentsDto
import com.ziracode.madmovil.data.dto.EmtRouteDto
import com.ziracode.madmovil.data.dto.EmtTimetableDto
import com.ziracode.madmovil.domain.LineInfo
import com.ziracode.madmovil.domain.Network
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Duration
import java.time.Instant

/**
 * The line screen and its map. EMT lines are keyed by label
 * (/lines/route/:label also carries the drawn route); CRTM lines by their
 * exact routeId (labels repeat across networks), with the route from
 * /crtm/lines/route. The stops are required; timetable, incidents and the
 * drawn route are extras that may fail without hiding the line.
 *
 * The last few lines stay in memory for a while, so opening the map of the
 * line just shown costs no requests.
 */
class LinesRepository(private val api: ApiClient, private val clock: () -> Instant = Instant::now) {

    private data class Cached(val line: LineInfo, val at: Instant)

    private val recent = object : LinkedHashMap<String, Cached>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > MAX_CACHED
    }

    suspend fun line(network: Network, label: String, routeId: String?): ApiResult<LineInfo> {
        val key = "$network|$label|$routeId"
        synchronized(recent) { recent[key] }?.takeIf { Duration.between(it.at, clock()) < KEEP }?.let {
            return ApiResult.Success(it.line, "", it.at)
        }
        val result = if (network == Network.EMT || routeId == null) emt(label) else crtm(routeId, network)
        if (result is ApiResult.Success) synchronized(recent) { recent[key] = Cached(result.data, clock()) }
        return result
    }

    private suspend fun emt(label: String): ApiResult<LineInfo> = coroutineScope {
        val route = async { api.get(listOf("lines", "route", label), EmtRouteDto.serializer()) }
        val timetable = async { api.get(listOf("lines", "timetable", label), EmtTimetableDto.serializer()) }
        val incidents = async { api.get(listOf("lines", "incidents", label), EmtIncidentsDto.serializer()) }
        route.await().map { data, _, _ ->
            LineMapper.emt(
                data,
                (timetable.await() as? ApiResult.Success)?.data,
                (incidents.await() as? ApiResult.Success)?.data,
            )
        }
    }

    private suspend fun crtm(routeId: String, network: Network): ApiResult<LineInfo> = coroutineScope {
        val detail = async { api.get(listOf("crtm", "lines", "detail", routeId), CrtmLineDetailDto.serializer()) }
        val timetable = async { api.get(listOf("crtm", "lines", "timetable", routeId), CrtmLineTimetableDto.serializer()) }
        val shape = async { api.get(listOf("crtm", "lines", "route", routeId), CrtmLineRouteDto.serializer()) }
        // Only Cercanías publishes incidents; other networks would answer "not available".
        val incidents = if (network == Network.CERCANIAS) {
            async { api.get(listOf("crtm", "lines", "incidents", routeId), CrtmIncidentsDto.serializer()) }
        } else {
            null
        }
        val result = detail.await()
        if (result is ApiResult.Success && result.data.lines.none { it.routeId == routeId }) {
            return@coroutineScope ApiResult.NotFound(result.message)
        }
        result.map { data, _, _ ->
            LineMapper.crtm(
                data.lines.first { it.routeId == routeId },
                (timetable.await() as? ApiResult.Success)?.data,
                (incidents?.await() as? ApiResult.Success)?.data,
                (shape.await() as? ApiResult.Success)?.data,
            )
        }
    }

    private companion object {
        const val MAX_CACHED = 4
        val KEEP: Duration = Duration.ofMinutes(10)
    }
}
