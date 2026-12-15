package com.ziracode.madmovil.data

import com.ziracode.madmovil.Fixtures
import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.dto.CrtmArrivalsDto
import com.ziracode.madmovil.data.dto.EmtArrivalsDto
import com.ziracode.madmovil.data.dto.Envelope
import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Contract tests: real and synthetic API answers → domain board. Real
 * captures change when re-captured, so they only assert invariants.
 */
class ArrivalMapperTest {

    private fun emt(name: String): Board {
        val env = ApiClient.JSON.decodeFromString(Envelope.serializer(EmtArrivalsDto.serializer()), Fixtures.read(name))
        return ArrivalMapper.emtBoard(env.data!!, env.message, Instant.parse(env.timestamp))
    }

    private fun crtm(name: String): Board {
        val env = ApiClient.JSON.decodeFromString(Envelope.serializer(CrtmArrivalsDto.serializer()), Fixtures.read(name))
        return ArrivalMapper.crtmBoard(env.data!!, env.message, Instant.parse(env.timestamp))
    }

    private fun assertSorted(board: Board) {
        assertEquals(board.arrivals.sortedBy { it.estimatedAt }, board.arrivals)
    }

    // —— EMT ——

    @Test
    fun emtSentinelSecondsAreNoEstimate() {
        val now = Instant.parse("2026-12-14T01:00:00Z")
        val dto = com.ziracode.madmovil.data.dto.EmtArrivalsDto(
            stopId = "62",
            arrivals = listOf(
                com.ziracode.madmovil.data.dto.BusArrivalDto("N22", "BARRIO DE LA PAZ", 489, 8),
                com.ziracode.madmovil.data.dto.BusArrivalDto("N22", "BARRIO DE LA PAZ", 888888, 14814),
            ),
        )
        val board = ArrivalMapper.emtBoard(dto, "", now)
        assertEquals(listOf(false, true), board.arrivals.map { it.beyondHorizon })
    }

    @Test
    fun emtEstimatedTimeIsServerTimePlusSeconds() {
        val raw = Json.parseToJsonElement(Fixtures.read("emt_arrivals_62")).jsonObject
        val serverTime = Instant.parse(raw["timestamp"]!!.jsonPrimitive.content)
        val seconds = raw["data"]!!.jsonObject["arrivals"]!!.jsonArray
            .map { it.jsonObject["estimateArriveSec"]!!.jsonPrimitive.long }
            .sorted()

        val board = emt("emt_arrivals_62")

        assertEquals(StopRef.Emt("62"), board.stop)
        assertEquals(seconds.map { serverTime.plusSeconds(it) }, board.arrivals.map { it.estimatedAt })
        assertSorted(board)
        assertTrue(board.realtimeAvailable)
        assertTrue(board.arrivals.all { it.network == Network.EMT && it.realtime })
    }

    @Test
    fun emtNullMinutesMeansBeyondHorizon() {
        val json = """{"status":"success","message":"1","timestamp":"2026-12-13T08:00:00Z","data":{"stopId":"62",
            "arrivals":[{"line":"3","destination":"X","estimateArriveSec":3000,"arrivesInMin":null,"distanceM":9000,
            "busId":null,"busPosition":null}]}}"""
        val env = ApiClient.JSON.decodeFromString(Envelope.serializer(EmtArrivalsDto.serializer()), json)
        val arrival = ArrivalMapper.emtBoard(env.data!!, "", Instant.parse(env.timestamp)).arrivals.single()
        assertTrue(arrival.beyondHorizon)
        assertNull(arrival.vehiclePosition)
    }

    // —— CRTM real captures ——

    @Test
    fun crtmInterurbanTakesNetworkFromRouteId() {
        val board = crtm("crtm_arrivals_07301")
        assertEquals(StopRef.Crtm("07301"), board.stop)
        assertNotNull(board.stopName)
        assertNotNull(board.attribution)
        assertSorted(board)
        assertTrue(board.arrivals.all { it.network != Network.UNKNOWN })
    }

    @Test
    fun crtmBoardCarriesZoneAndMunicipality() {
        val bus = crtm("crtm_arrivals_07301")
        assertEquals("B1", bus.zone)
        assertEquals("Madrid", bus.municipality)
        // Cercanías stops come without a fare zone.
        assertEquals(null, crtm("crtm_arrivals_r_18000").zone)
        assertEquals(null, emt("emt_arrivals_62").zone)
    }

    @Test
    fun boardsCarryAccessibility() {
        val now = Instant.parse("2026-12-14T14:30:00Z")
        val crtm = ApiClient.JSON.decodeFromString(
            CrtmArrivalsDto.serializer(),
            """{"stopCode":"4_62","stop":{"code":"4_62","name":"LISTA","zone":"A",
               "accessibility":"none","accessibilityAsOf":"2026-05-29"},"realtime":{"available":true}}""",
        )
        val station = ArrivalMapper.crtmBoard(crtm, "", now)
        assertEquals(com.ziracode.madmovil.domain.Accessibility.NONE, station.accessibility)
        assertEquals(java.time.LocalDate.of(2026, 5, 29), station.accessibilityAsOf)

        val emt = ApiClient.JSON.decodeFromString(
            EmtArrivalsDto.serializer(),
            """{"stopId":"4455","accessibility":"total","accessibilityAsOf":"2026-05-29","arrivals":[]}""",
        )
        assertEquals(com.ziracode.madmovil.domain.Accessibility.TOTAL, ArrivalMapper.emtBoard(emt, "", now).accessibility)

        // null, missing or unknown values are "no data", never a guess.
        val unknown = ApiClient.JSON.decodeFromString(
            EmtArrivalsDto.serializer(),
            """{"stopId":"1","accessibility":"maybe","accessibilityAsOf":"soon","arrivals":[]}""",
        )
        assertNull(ArrivalMapper.emtBoard(unknown, "", now).accessibility)
        assertNull(ArrivalMapper.emtBoard(unknown, "", now).accessibilityAsOf)
        assertNull(emt("emt_arrivals_62").accessibility)
    }

    @Test
    fun crtmDegradedBoardHasNoLiveRows() {
        // 09103 alternates between degraded and live: only the invariant holds.
        val board = crtm("crtm_arrivals_09103")
        assertSorted(board)
        if (!board.realtimeAvailable) assertTrue(board.arrivals.none { it.realtime })
    }

    @Test
    fun crtmEmptyBoardWithRealtimeIsLegitimate() {
        for (name in listOf("crtm_arrivals_10_1", "crtm_arrivals_r_18000", "crtm_arrivals_r_60200")) {
            val board = crtm(name)
            assertSorted(board)
            assertFalse(name, board.noScheduleData)
        }
    }

    @Test
    fun crtmMetroItemsCarryTheirNetwork() {
        val board = crtm("crtm_arrivals_4_12")
        assertSorted(board)
        assertTrue(board.arrivals.all { it.network == Network.METRO })
    }

    /** Official Metro displays: live rows with their platform (side of the station). */
    @Test
    fun crtmMetroTeleindicadoresCarryPlatforms() {
        val board = crtm("crtm_arrivals_4_12_metro")
        assertSorted(board)
        assertTrue(board.arrivals.all { it.network == Network.METRO && it.realtime })
        assertTrue(board.arrivals.all { it.platform == null || it.platform!!.isNotBlank() })
    }

    /** A line with no doc in the feed (L3 today) comes with routeId and dir null: still metro. */
    @Test
    fun metroRowWithoutRouteIdKeepsNetworkAndPlatform() {
        val json = """{"status":"success","timestamp":"2026-12-14T08:00:00Z","data":{"stopCode":"4_12",
            "realtime":{"available":true,"source":"metro-teleindicadores"},
            "departures":[
              {"line":"3","routeId":null,"network":"metro","dest":"Moncloa","dir":null,"scheduledISO":null,
               "estimatedISO":"2026-12-14T08:03:00Z","arrivesInMin":3,"realtime":true,"platform":"1"},
              {"line":"3","routeId":null,"network":null,"dest":"Villaverde Alto","dir":null,
               "estimatedISO":"2026-12-14T08:04:00Z","arrivesInMin":4,"realtime":true}]}}"""
        val env = ApiClient.JSON.decodeFromString(Envelope.serializer(CrtmArrivalsDto.serializer()), json)
        val board = ArrivalMapper.crtmBoard(env.data!!, env.message, Instant.parse(env.timestamp))
        val (withPlatform, degraded) = board.arrivals
        assertEquals(Network.METRO, withPlatform.network)
        assertEquals("1", withPlatform.platform)
        // No network nor routeId: the stop code says metro; no platform, nothing painted.
        assertEquals(Network.METRO, degraded.network)
        assertNull(degraded.platform)
    }

    // —— CRTM synthetic: every optional field of CRTMArrivalItem ——

    @Test
    fun cercaniasRealtimeOverlayFields() {
        val board = crtm("synthetic_crtm_arrivals_cercanias")
        assertEquals(listOf("C4a", "C3", "C5", "C2"), board.arrivals.map { it.line })
        assertTrue(board.arrivals.all { it.network == Network.CERCANIAS })

        val (canceled, delayed, added, stale) = board.arrivals
        assertTrue(canceled.canceled)
        assertEquals("3", canceled.platform)

        assertEquals(180, delayed.delaySec)
        assertEquals("5", delayed.platform)
        assertEquals(true, delayed.accessible)
        assertEquals(Instant.parse("2026-12-13T08:10:00Z"), delayed.scheduledAt)
        assertNotNull(delayed.vehiclePosition)

        assertTrue(added.added)
        assertNull(added.destination)
        assertNull(added.scheduledAt)

        assertTrue(stale.stale)
        assertFalse(stale.realtime)
    }

    @Test
    fun degradedToScheduleIsNotAnError() {
        val board = crtm("synthetic_crtm_arrivals_degraded")
        assertFalse(board.realtimeAvailable)
        val row = board.arrivals.single()
        assertFalse(row.realtime)
        assertEquals(Network.URBAN, row.network)
        assertEquals(Instant.parse("2026-12-13T00:00:00Z"), row.scheduledAt)
    }

    @Test
    fun metroWithoutTimetablesIsFlagged() {
        val board = crtm("synthetic_crtm_arrivals_metro_no_schedule")
        assertTrue(board.noScheduleData)
        assertEquals(listOf("1", "3"), board.arrivals.map { it.line })
    }

    @Test
    fun brokenEstimatedTimeDropsOnlyThatRow() {
        val json = """{"status":"success","timestamp":"2026-12-13T08:00:00Z","data":{"stopCode":"07301",
            "departures":[{"line":"1","estimatedISO":"not a date"},{"line":"2","estimatedISO":"2026-12-13T08:05:00Z"}],
            "realtime":{"available":true}}}"""
        val env = ApiClient.JSON.decodeFromString(Envelope.serializer(CrtmArrivalsDto.serializer()), json)
        val board = ArrivalMapper.crtmBoard(env.data!!, "", Instant.parse(env.timestamp))
        assertEquals(listOf("2"), board.arrivals.map { it.line })
    }
}
