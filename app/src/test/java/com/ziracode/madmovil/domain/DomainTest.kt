package com.ziracode.madmovil.domain

import com.ziracode.madmovil.data.api.RateLimitGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class RetryPolicyTest {

    private val now = Instant.parse("2026-12-13T08:00:00Z")

    @Test
    fun secondsHeader() = assertEquals(now.plusSeconds(60), RetryPolicy.retryAt("60", now))

    @Test
    fun httpDateHeader() =
        assertEquals(now.plusSeconds(90), RetryPolicy.retryAt("Sun, 13 Dec 2026 08:01:30 GMT", now))

    @Test
    fun missingOrBrokenHeaderUsesDefault() {
        assertEquals(now.plusSeconds(60), RetryPolicy.retryAt(null, now))
        assertEquals(now.plusSeconds(60), RetryPolicy.retryAt("soon", now))
    }

    @Test
    fun absurdValuesAreBounded() {
        assertEquals(now.plusSeconds(600), RetryPolicy.retryAt("999999", now))
        assertEquals(now.plusSeconds(1), RetryPolicy.retryAt("-5", now))
    }
}

class DeviceIdTest {

    private var counter = 0
    private val newId = { "id-${++counter}" }

    @Test
    fun createsAnIdWhenThereIsNone() {
        val stored = DeviceId.current(null, Instant.parse("2026-12-13T10:00:00Z"), newId)
        assertEquals(DeviceId.Stored("id-1", LocalDate.of(2026, 12, 13)), stored)
    }

    @Test
    fun keepsTheIdDuringTheMadridDay() {
        val first = DeviceId.current(null, Instant.parse("2026-12-13T00:30:00Z"), newId)
        // 22:59 UTC is still the 13th in Madrid (UTC+1 in winter).
        val later = DeviceId.current(first, Instant.parse("2026-12-13T22:59:00Z"), newId)
        assertEquals(first, later)
    }

    @Test
    fun changesAtMadridMidnightNotUtcMidnight() {
        val first = DeviceId.current(null, Instant.parse("2026-12-13T12:00:00Z"), newId)
        val next = DeviceId.current(first, Instant.parse("2026-12-13T23:00:00Z"), newId)
        assertNotEquals(first.id, next.id)
        assertEquals(LocalDate.of(2026, 12, 14), next.day)
    }

    @Test
    fun summerTimeMidnight() {
        // 22:30 UTC on 1 August is 00:30 on 2 August in Madrid (UTC+2).
        val first = DeviceId.current(null, Instant.parse("2026-08-01T21:30:00Z"), newId)
        val next = DeviceId.current(first, Instant.parse("2026-08-01T22:30:00Z"), newId)
        assertEquals(LocalDate.of(2026, 8, 2), next.day)
    }
}

class RateLimitGateTest {

    @Test
    fun groupsFollowTheServerLimiter() {
        assertEquals("stops", RateLimitGate.groupOf("/stops/arrivals/62"))
        assertEquals("crtm", RateLimitGate.groupOf("/crtm/stops/arrivals/07301"))
        assertEquals("lines", RateLimitGate.groupOf("/lines/route/1"))
        assertEquals("search", RateLimitGate.groupOf("/search?q=sol"))
        assertEquals("connections", RateLimitGate.groupOf("/connections/emt/602"))
        assertEquals("vault", RateLimitGate.groupOf("/api/favorites/vault"))
        assertEquals("other", RateLimitGate.groupOf("/health"))
    }

    @Test
    fun blockExpires() {
        var now = Instant.parse("2026-12-13T08:00:00Z")
        val gate = RateLimitGate { now }
        gate.block("/stops/arrivals/62", now.plusSeconds(60))
        assertEquals(now.plusSeconds(60), gate.blockedUntil("/stops/detail/62"))
        assertNull(gate.blockedUntil("/crtm/stops/arrivals/1"))
        now = now.plusSeconds(61)
        assertNull(gate.blockedUntil("/stops/arrivals/62"))
    }

    @Test
    fun aShorterBlockNeverShortensALongerOne() {
        val now = Instant.parse("2026-12-13T08:00:00Z")
        val gate = RateLimitGate { now }
        gate.block("/stops", now.plusSeconds(300))
        gate.block("/stops", now.plusSeconds(60))
        assertEquals(now.plusSeconds(300), gate.blockedUntil("/stops"))
    }
}

class StopAndNetworkTest {

    @Test
    fun favoriteIdsMatchTheWebFormat() {
        assertEquals("62", StopRef.Emt("62").favoriteId)
        assertEquals("crtm:07301", StopRef.Crtm("07301").favoriteId)
        assertEquals(StopRef.Crtm("07301"), StopRef.fromFavoriteId("crtm:07301"))
        assertEquals(StopRef.Emt("62"), StopRef.fromFavoriteId("62"))
    }

    @Test
    fun crtmCodesStayRaw() = assertEquals("07301", StopRef.fromFavoriteId("crtm:07301").code)

    @Test
    fun networksFromRouteIdAndStopCode() {
        assertEquals(Network.INTERURBAN, Network.fromRouteId("8_N_202___"))
        assertEquals(Network.URBAN, Network.fromRouteId("9__1__152_"))
        assertEquals(Network.METRO, Network.fromRouteId("4__2___"))
        assertEquals(Network.LIGHT_RAIL, Network.fromRouteId("10__ML1___"))
        assertEquals(Network.CERCANIAS, Network.fromRouteId("10T_C1"))
        assertEquals(Network.EMT, Network.fromApi("emt"))
        assertEquals(Network.UNKNOWN, Network.fromRouteId(null))
        assertEquals(Network.CERCANIAS, Network.fromCrtmStopCode("r_18000"))
        assertEquals(Network.LIGHT_RAIL, Network.fromCrtmStopCode("10_1"))
        assertEquals(Network.METRO, Network.fromCrtmStopCode("4_12"))
        assertEquals(Network.UNKNOWN, Network.fromCrtmStopCode("07301"))
    }

    @Test
    fun minutesUntilNeverNegative() {
        val now = Instant.parse("2026-12-13T08:00:00Z")
        fun arrival(at: Instant) = Arrival("1", Network.EMT, null, at, realtime = true)
        assertEquals(0L, arrival(now.minusSeconds(30)).minutesUntil(now))
        assertEquals(0L, arrival(now.plusSeconds(59)).minutesUntil(now))
        assertEquals(3L, arrival(now.plusSeconds(234)).minutesUntil(now))
    }
}

class LineColorsTest {

    private val allLabels = listOf(
        "ML1" to Network.LIGHT_RAIL, "ML2" to Network.LIGHT_RAIL, "ML3" to Network.LIGHT_RAIL, "ML4" to Network.LIGHT_RAIL,
        "C1" to Network.CERCANIAS, "C5" to Network.CERCANIAS, "C10" to Network.CERCANIAS,
        "1" to Network.METRO, "6" to Network.METRO, "12" to Network.METRO, "R" to Network.METRO,
        "27" to Network.EMT, "1" to Network.URBAN, "N202" to Network.INTERURBAN, "X" to Network.UNKNOWN,
    )

    @Test
    fun everyChipReachesWcagAa() {
        for ((label, network) in allLabels) {
            val chip = LineColors.chip(label, network)
            val ratio = LineColors.contrastRatio(chip.background, chip.text)
            assertTrue("$label/$network: $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun metroColoursOnlyInMetroContext() {
        // '1' is metro line 1 (light blue) only in a metro context; a town bus '1' is red.
        assertNotEquals(LineColors.chip("1", Network.METRO), LineColors.chip("1", Network.URBAN))
    }

    @Test
    fun darkColourKeepsItsBackground() {
        val chip = LineColors.accessible(0x2C2A86)
        assertEquals(0x2C2A86, chip.background)
        assertEquals(LineColors.WHITE, chip.text)
    }
}

class TransportModeTest {

    @Test
    fun modeByNetwork() {
        assertEquals(TransportMode.BUS, TransportMode.of(Network.EMT))
        assertEquals(TransportMode.BUS, TransportMode.of(Network.INTERURBAN))
        assertEquals(TransportMode.BUS, TransportMode.of(Network.UNKNOWN))
        assertEquals(TransportMode.METRO, TransportMode.of(Network.METRO))
        assertEquals(TransportMode.TRAIN, TransportMode.of(Network.CERCANIAS))
        assertEquals(TransportMode.TRAM, TransportMode.of(Network.LIGHT_RAIL))
    }

    @Test
    fun everyNetworkToneHasAReadableGlyph() = Network.entries.forEach { network ->
        val box = LineColors.accessible(LineColors.network(network))
        assertTrue(network.name, LineColors.contrastRatio(box.background, box.text) >= 4.5)
    }
}
