package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.data.dto.CrtmNearbyDto
import com.ziracode.madmovil.data.dto.EmtNearbyDto
import com.ziracode.madmovil.data.dto.SearchDto
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.domain.LineResult
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.SearchResults
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.domain.StopResult
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.math.roundToInt

/** Search box and stops near a point (EMT + CRTM merged by distance). */
class SearchRepository(private val api: ApiClient) {

    suspend fun search(query: String, lines: Int = 8, stops: Int = 20): ApiResult<SearchResults> =
        api.get(
            listOf("search"),
            SearchDto.serializer(),
            mapOf("q" to query.take(60), "lines" to lines.toString(), "stops" to stops.toString()),
        ).map { data, _, _ -> SearchMapper.search(data) }

    /**
     * Both families in parallel; one failing still gives the other. Fails
     * only when both fail (the EMT failure is reported).
     */
    suspend fun nearby(point: LatLon, radiusM: Int = 500): ApiResult<List<StopResult>> = coroutineScope {
        val query = mapOf("lat" to point.latitude.toString(), "lon" to point.longitude.toString(), "radius" to radiusM.toString())
        val emt = async { api.get(listOf("stops", "nearby"), EmtNearbyDto.serializer(), query) }
        val crtm = async { api.get(listOf("crtm", "stops", "nearby"), CrtmNearbyDto.serializer(), query) }
        val e = emt.await()
        val c = crtm.await()
        if (e is ApiResult.Failure && c is ApiResult.Failure) return@coroutineScope e
        val now = (e as? ApiResult.Success)?.serverTime ?: (c as ApiResult.Success).serverTime
        val stops = SearchMapper.nearby((e as? ApiResult.Success)?.data, (c as? ApiResult.Success)?.data)
        ApiResult.Success(stops, "", now)
    }
}

/** Pure mapping, tested on the JVM. */
object SearchMapper {

    fun search(dto: SearchDto) = SearchResults(
        query = dto.query,
        lines = dto.lines.results.map {
            LineResult(Network.fromApi(it.network), it.label, it.id, it.name)
        },
        stops = dto.stops.results.map {
            StopResult(
                stop = if (it.source == "emt") StopRef.Emt(it.id) else StopRef.Crtm(it.id),
                name = it.name.ifBlank { it.id },
                municipality = it.municipality,
                networks = it.networks.map(Network::fromApi).filter { n -> n != Network.UNKNOWN },
                lines = it.lines,
            )
        },
        totalLines = dto.lines.count,
        totalStops = dto.stops.count,
        degraded = dto.degraded.isNotEmpty(),
    )

    fun nearby(emt: EmtNearbyDto?, crtm: CrtmNearbyDto?): List<StopResult> {
        val emtStops = emt?.stops.orEmpty().map {
            StopResult(
                stop = StopRef.Emt(it.stopId),
                name = it.name.ifBlank { it.stopId },
                municipality = null,
                networks = listOf(Network.EMT),
                lines = it.lines,
                distanceM = it.distanceM.roundToInt(),
                position = it.coordinates?.let { c -> LatLon(c.latitude, c.longitude) },
            )
        }
        val crtmStops = crtm?.stops.orEmpty().map {
            val byCode = Network.fromCrtmStopCode(it.code)
            val fromApi = it.networks.map(Network::fromApi).filter { n -> n != Network.UNKNOWN }.distinct()
            StopResult(
                stop = StopRef.Crtm(it.code),
                name = it.name.ifBlank { it.code },
                municipality = it.municipality,
                networks = fromApi.ifEmpty { if (byCode == Network.UNKNOWN) emptyList() else listOf(byCode) },
                lines = it.lines,
                distanceM = it.distanceM.roundToInt(),
                position = if (it.lat != null && it.lon != null) LatLon(it.lat, it.lon) else null,
            )
        }
        return (emtStops + crtmStops).sortedBy { it.distanceM }
    }
}
