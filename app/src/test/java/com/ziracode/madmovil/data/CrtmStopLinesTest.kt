package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.dto.CrtmLineSummaryDto
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.ScheduledDeparture
import com.ziracode.madmovil.domain.StopLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Lines of a CRTM stop: label → catalogue line as the web does, next pass, order. */
class CrtmStopLinesTest {

    private fun line(label: String, routeId: String, network: String, town: String?, noSchedule: Boolean = false) =
        CrtmLineSummaryDto(label, routeId, "Line $routeId", network, town, noSchedule = noSchedule)

    private val catalog = listOf(
        line("223", "8__223___", "interurban", "Madrid"),
        line("N202", "8_N_202___", "interurban", "Torrejón de Ardoz"),
        line("1A", "9__1_A_113_", "urban", "Pinto"),
        line("1A", "9__1_A_005_", "urban", "Alcalá de Henares"),
        line("1", "4__1___", "metro", "Madrid", noSchedule = true),
        line("1", "9__1__080_", "urban", "Majadahonda"),
        line("1", "9__1__127_", "urban", "Madrid"),
    )

    @Test
    fun aUniqueLabelResolvesWhateverTheTown() {
        val lines = StopMapper.crtmStopLines("11428", listOf("223", "N202"), "Alcalá de Henares", emptyMap(), catalog)
        assertEquals(listOf("8__223___", "8_N_202___"), lines.map { it.routeId })
        assertTrue(lines.all { it.network == Network.INTERURBAN })
    }

    @Test
    fun aRepeatedUrbanLabelGoesByTheStopsTown() {
        val line = StopMapper.crtmStopLines("21436", listOf("1A"), "  Alcalá  de Henares ", emptyMap(), catalog).single()
        assertEquals("9__1_A_005_", line.routeId)
        assertEquals(Network.URBAN, line.network)
    }

    @Test
    fun aStationCodeChoosesItsOwnNetwork() {
        // Sol: no town in the data, and "1" is also an urban line in Madrid.
        val line = StopMapper.crtmStopLines("4_12", listOf("1"), null, emptyMap(), catalog).single()
        assertEquals("4__1___", line.routeId)
        assertTrue(line.noSchedule)
    }

    @Test
    fun aStationLineMissingFromTheCatalogueIsNotTakenForABus() {
        // Sol's board shows metro 3, which /crtm/lines lacks; urban 3s exist elsewhere.
        val withUrban3 = catalog + line("3", "9__3__080_", "urban", "Majadahonda")
        val line = StopMapper.crtmStopLines("4_12", listOf("3"), null, mapOf("3" to Network.METRO), withUrban3).single()
        assertNull(line.routeId)
        assertEquals(Network.METRO, line.network)
        assertNull(line.name)
    }

    @Test
    fun theBoardsNetworkWinsOverTheStationsOwn() {
        // Pinar (light rail station) also shows metro lines on its board.
        val line = StopMapper.crtmStopLines("10_1", listOf("1"), "Madrid", mapOf("1" to Network.METRO), catalog).single()
        assertEquals("4__1___", line.routeId)
    }

    @Test
    fun theBoardsNetworkSettlesALabelTheTownCannot() {
        val boardSays = mapOf("1" to Network.URBAN)
        val line = StopMapper.crtmStopLines("12345", listOf("1"), "Madrid", boardSays, catalog).single()
        assertEquals("9__1__127_", line.routeId)
    }

    @Test
    fun noSingleMatchLeavesTheLineUnopenable() {
        val lines = StopMapper.crtmStopLines("12345", listOf("1A", "X9"), "Getafe", emptyMap(), catalog)
        assertNull(lines[0].routeId)
        // Both 1A are urban: the chip keeps the urban tone.
        assertEquals(Network.URBAN, lines[0].network)
        assertNull(lines[1].routeId)
        assertEquals(Network.UNKNOWN, lines[1].network)
        assertNull(lines[1].name)
        assertFalse(lines[1].noSchedule)
    }

    @Test
    fun unionKeepsTheStopsLinesAndAddsTheBoardsInOrder() {
        val all = StopLines.union(listOf("N202", "223", "824", "229"), listOf("223", "1B", ""))
        assertEquals(listOf("223", "229", "824", "1B", "N202"), all)
    }

    @Test
    fun nightLabels() {
        assertTrue(StopLines.isNight("N202"))
        assertTrue(StopLines.isNight("N1"))
        assertFalse(StopLines.isNight("223"))
        assertFalse(StopLines.isNight("NA"))
        assertFalse(StopLines.isNight("C4a"))
    }

    @Test
    fun nextPassIsTheFirstNotGoneOfEachLine() {
        val now = Instant.parse("2026-12-14T22:00:00Z")
        fun dep(line: String, at: String, headsign: String) =
            ScheduledDeparture(line, Network.INTERURBAN, headsign, Instant.parse(at), stale = false)
        val next = StopLines.nextByLine(
            listOf(
                dep("223", "2026-12-14T21:59:00Z", "gone"),
                dep("N202", "2026-12-15T00:10:00Z", "second"),
                dep("223", "2026-12-14T22:05:00Z", "first"),
                dep("N202", "2026-12-15T00:00:00Z", "first"),
            ),
            now,
        )
        assertEquals("first", next["223"]?.headsign)
        assertEquals(Instant.parse("2026-12-15T00:00:00Z"), next["N202"]?.departureAt)
        assertNull(next["229"])
    }
}
