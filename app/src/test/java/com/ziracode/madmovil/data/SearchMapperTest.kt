package com.ziracode.madmovil.data

import com.ziracode.madmovil.Fixtures
import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.dto.CrtmNearbyDto
import com.ziracode.madmovil.data.dto.CrtmNearbyStopDto
import com.ziracode.madmovil.data.dto.EmtNearbyDto
import com.ziracode.madmovil.data.dto.Envelope
import com.ziracode.madmovil.data.dto.SearchDto
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** /search and nearby from real captures (invariants only). */
class SearchMapperTest {

    private fun <T> data(name: String, serializer: KSerializer<T>): T =
        ApiClient.JSON.decodeFromString(Envelope.serializer(serializer), Fixtures.read(name)).data!!

    @Test
    fun searchMixesFamiliesWithTheirNetworks() {
        val sol = SearchMapper.search(data("search_sol", SearchDto.serializer()))
        assertTrue(sol.stops.isNotEmpty())
        assertTrue(sol.stops.any { it.stop is StopRef.Emt })
        assertTrue(sol.stops.any { it.stop is StopRef.Crtm })
        assertTrue(sol.stops.all { it.networks.isNotEmpty() })
        assertTrue(sol.totalStops >= sol.stops.size)
    }

    @Test
    fun duplicatedLabelsKeepTheirNetwork() {
        val one = SearchMapper.search(data("search_1", SearchDto.serializer()))
        val ones = one.lines.filter { it.label == "1" }
        assertTrue(ones.size > 1)
        assertTrue(ones.none { it.network == Network.UNKNOWN })
        assertTrue(ones.map { it.network }.distinct().size > 1)
    }

    @Test
    fun nearbyMergesBothFamiliesByDistance() {
        val stops = SearchMapper.nearby(
            data("emt_nearby_sol", EmtNearbyDto.serializer()),
            data("crtm_nearby_sol", CrtmNearbyDto.serializer()),
        )
        assertTrue(stops.any { it.stop is StopRef.Emt })
        assertTrue(stops.any { it.stop is StopRef.Crtm })
        assertEquals(stops.sortedBy { it.distanceM }, stops)
        assertTrue(stops.all { it.distanceM != null && it.position != null })
        // Sol metro is the closest CRTM stop of the capture point.
        assertEquals(Network.METRO, stops.first { it.stop is StopRef.Crtm }.mainNetwork)
    }

    @Test
    fun crtmNearbyTakesTheNetworksOfTheApi() {
        val sol = SearchMapper.nearby(null, data("crtm_nearby_sol", CrtmNearbyDto.serializer()))
        assertTrue(sol.all { it.networks.isNotEmpty() })
        // A bus stop (numeric code) only knows its networks from the API.
        val bus = CrtmNearbyDto(
            stops = listOf(
                CrtmNearbyStopDto(code = "07301", networks = listOf("interurban", "urban", "interurban")),
                CrtmNearbyStopDto(code = "08888"),
            ),
        )
        val stops = SearchMapper.nearby(null, bus)
        assertEquals(listOf(Network.INTERURBAN, Network.URBAN), stops[0].networks)
        assertTrue(stops[1].networks.isEmpty())
    }

    @Test
    fun nearbyWorksWithOnlyOneFamily() {
        val stops = SearchMapper.nearby(null, data("crtm_nearby_sol", CrtmNearbyDto.serializer()))
        assertTrue(stops.isNotEmpty())
        assertTrue(stops.all { it.stop is StopRef.Crtm })
    }
}
