package com.ziracode.madmovil.domain

import com.ziracode.madmovil.Fixtures
import com.ziracode.madmovil.data.ArrivalMapper
import com.ziracode.madmovil.data.FareMapper
import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.dto.CrtmArrivalsDto
import com.ziracode.madmovil.data.dto.CrtmStopSummaryDto
import com.ziracode.madmovil.data.dto.Envelope
import com.ziracode.madmovil.data.dto.FareProductDto
import com.ziracode.madmovil.data.dto.FareUpcomingDto
import com.ziracode.madmovil.data.dto.FaresDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Price sheet: mapping, the switch to approved prices and the single ticket of a stop. */
class FaresTest {

    private fun product(
        id: String,
        cents: Int,
        networks: List<String>,
        kind: String = "single",
        max: Int? = null,
        zoneCount: Int? = null,
    ) = FareProductDto(
        id = id, kind = kind, name = id, networks = networks, zoneCount = zoneCount,
        priceCents = cents, priceMaxCents = max,
    )

    private val dto = FaresDto(
        validFrom = "2026-01-01",
        reviewedAt = "2026-12-14",
        products = listOf(
            product("emt-airport-express-single", 500, listOf("emt")),
            product("emt-single", 150, listOf("emt")),
            product("metro-a-single", 150, listOf("metro", "ml"), max = 200),
            product("metro-sur-single", 150, listOf("metro")),
            product("urban-single", 150, listOf("urban")),
            product("interurban-single", 300, listOf("interurban")),
            product("metrobus-10", 730, listOf("metro", "emt"), kind = "tenTrips"),
            product("cercanias-single-2z", 170, listOf("cercanias"), zoneCount = 2),
            product("cercanias-single-7z", 550, listOf("cercanias"), zoneCount = 7),
            product("cercanias-single-green", 870, listOf("cercanias")),
        ),
        upcoming = FareUpcomingDto(
            validFrom = "2027-01-01",
            products = listOf(product("metro-a-single", 150, listOf("metro", "ml"))),
        ),
    )

    private val sheet = FareMapper.sheet(dto)!!

    // —— Mapping ——

    @Test
    fun realCaptureMapsEveryProduct() {
        val env = ApiClient.JSON.decodeFromString(Envelope.serializer(FaresDto.serializer()), Fixtures.read("fares"))
        val real = FareMapper.sheet(env.data!!)!!
        assertEquals(env.data!!.products.size, real.products.size)
        assertEquals(real.products.size, real.products.map { it.id }.toSet().size)
        assertTrue(real.products.all { it.priceCents >= 0 && it.networks.isNotEmpty() })
        assertTrue(real.products.none { it.kind == FareKind.OTHER })
        // Every product points at a source the sheet lists.
        assertTrue(real.products.all { it.sourceId == null || real.source(it.sourceId) != null })
        // The two singles the stop header relies on without ids from the board.
        assertNotNull(real.product(Fares.EMT_SINGLE))
        assertTrue(real.products.any { it.kind == FareKind.SINGLE && Network.CERCANIAS in it.networks })
    }

    @Test
    fun aRangeKeepsItsTopAndAFlatPriceHasNone() {
        assertEquals(200, sheet.product("metro-a-single")!!.priceMaxCents)
        assertNull(sheet.product("emt-single")!!.priceMaxCents)
        // A top equal to the price is no range.
        val flat = FareMapper.sheet(dto.copy(products = listOf(product("x", 150, listOf("emt"), max = 150))))!!
        assertNull(flat.product("x")!!.priceMaxCents)
    }

    @Test
    fun brokenRowsAndUnknownValuesDoNotBreakTheSheet() {
        val odd = dto.copy(
            products = listOf(
                product("neg", -1, listOf("emt")),
                product("future", 100, listOf("emt", "hyperloop"), kind = "monthlyCap"),
            ),
        )
        val mapped = FareMapper.sheet(odd)!!
        assertNull(mapped.product("neg"))
        assertEquals(FareKind.OTHER, mapped.product("future")!!.kind)
        assertEquals(setOf(Network.EMT), mapped.product("future")!!.networks)
        assertNull(FareMapper.sheet(dto.copy(validFrom = "soon")))
    }

    // —— Approved prices ——

    @Test
    fun upcomingPricesApplyOnTheirMadridDate() {
        val before = sheet.effectiveOn(LocalDate.of(2026, 12, 31))
        assertEquals(200, before.product("metro-a-single")!!.priceMaxCents)
        assertNotNull(before.upcomingFor("metro-a-single"))

        val after = sheet.effectiveOn(LocalDate.of(2027, 1, 1))
        assertNull(after.product("metro-a-single")!!.priceMaxCents)
        assertEquals(LocalDate.of(2027, 1, 1), after.validFrom)
        assertNull(after.upcoming)
        assertNull(after.upcomingFor("metro-a-single"))
        // Same order and the rest untouched.
        assertEquals(sheet.products.map { it.id }, after.products.map { it.id })
        assertEquals(sheet.product("emt-single"), after.product("emt-single"))
    }

    @Test
    fun aNewTicketInUpcomingIsAdded() {
        val withNew = dto.copy(
            upcoming = FareUpcomingDto("2027-01-01", products = listOf(product("new-single", 100, listOf("metro")))),
        )
        val after = FareMapper.sheet(withNew)!!.effectiveOn(LocalDate.of(2027, 1, 2))
        assertEquals(100, after.product("new-single")!!.priceCents)
        assertEquals(dto.products.size + 1, after.products.size)
    }

    // —— Single ticket of a stop ——

    @Test
    fun emtStopsTakeTheOrdinarySingle() {
        val fare = Fares.forStop(sheet, Network.EMT, emptyList())!!
        assertEquals(listOf("emt-single"), fare.productIds)
        assertEquals(150, fare.minCents)
        assertEquals(150, fare.maxCents)
        assertFalse(fare.several)
    }

    @Test
    fun metroZoneAIsARangeUntil2027() {
        val now = Fares.forStop(sheet, Network.METRO, listOf("metro-a-single"))!!
        assertEquals(150 to 200, now.minCents to now.maxCents)
        assertFalse(now.several)
        val later = Fares.forStop(sheet.effectiveOn(LocalDate.of(2027, 1, 1)), Network.METRO, listOf("metro-a-single"))!!
        assertEquals(150 to 150, later.minCents to later.maxCents)
    }

    @Test
    fun aPoleWithUrbanAndInterurbanLinesSaysFromTheCheapest() {
        val fare = Fares.forStop(sheet, Network.URBAN, listOf("urban-single", "interurban-single"))!!
        assertTrue(fare.several)
        assertEquals(150 to 300, fare.minCents to fare.maxCents)
    }

    @Test
    fun cercaniasShowsItsWholeTableWithoutGuessingTheZone() {
        val fare = Fares.forStop(sheet, Network.CERCANIAS, emptyList())!!
        assertTrue(fare.several)
        assertEquals(170 to 870, fare.minCents to fare.maxCents)
        assertEquals(3, fare.productIds.size)
    }

    @Test
    fun noIdsUnknownIdsOrNonSinglesGiveNothing() {
        assertNull(Fares.forStop(sheet, Network.METRO, emptyList()))
        assertNull(Fares.forStop(sheet, Network.METRO, listOf("gone-single")))
        assertNull(Fares.forStop(sheet, Network.METRO, listOf("metrobus-10")))
        // Unknown network (a CRTM bus stop before its board names it) still uses the ids.
        assertEquals(listOf("interurban-single"), Fares.forStop(sheet, Network.UNKNOWN, listOf("interurban-single"))!!.productIds)
    }

    // —— Prices screen ——

    @Test
    fun screenSectionsFollowTheirOrderAndSkipEmptyOnes() {
        val groups = Fares.groups(sheet)
        assertEquals(
            listOf(FareGroup.SINGLE_EMT, FareGroup.SINGLE_RAIL, FareGroup.SINGLE_BUS, FareGroup.SINGLE_CERCANIAS, FareGroup.TEN_TRIPS),
            groups.map { it.first },
        )
        // The sheet's order inside a section.
        assertEquals(listOf("emt-airport-express-single", "emt-single"), groups[0].second.map { it.id })
        assertEquals(sheet.products.size, groups.sumOf { it.second.size })
    }

    @Test
    fun realSheetPutsEveryNetworkSingleInItsSection() {
        val env = ApiClient.JSON.decodeFromString(Envelope.serializer(FaresDto.serializer()), Fixtures.read("fares"))
        val real = FareMapper.sheet(env.data!!)!!
        val groups = Fares.groups(real).toMap()
        assertTrue(groups.getValue(FareGroup.SINGLE_RAIL).any { it.id == "metro-a-single" })
        assertTrue(groups.getValue(FareGroup.SINGLE_BUS).any { it.id == "interurban-single" })
        assertTrue(groups.getValue(FareGroup.SINGLE_CERCANIAS).all { Network.CERCANIAS in it.networks })
        assertTrue(FareGroup.SINGLE_OTHER !in groups)
        assertEquals(FareGroup.SINGLE_RAIL, Fares.singleGroup(Network.LIGHT_RAIL))
        assertEquals(FareGroup.SINGLE_BUS, Fares.singleGroup(Network.INTERURBAN))
    }

    @Test
    fun boardCarriesTheStopFareIds() {
        val board = ArrivalMapper.crtmBoard(
            CrtmArrivalsDto(
                stopCode = "07301",
                stop = CrtmStopSummaryDto(
                    code = "07301", name = "X", zone = "B1",
                    singleFares = listOf("interurban-single", " ", "urban-single", "interurban-single"),
                ),
            ),
            "",
            Instant.parse("2026-12-14T20:00:00Z"),
        )
        assertEquals(listOf("interurban-single", "urban-single"), board.singleFares)
    }
}
