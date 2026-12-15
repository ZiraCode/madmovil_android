package com.ziracode.madmovil.data

import com.ziracode.madmovil.Fixtures
import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.dto.ConnectionsDto
import com.ziracode.madmovil.data.dto.CrtmLinesDto
import com.ziracode.madmovil.data.dto.CrtmScheduleDto
import com.ziracode.madmovil.data.dto.EmtLinesDto
import com.ziracode.madmovil.data.dto.EmtStopDetailDto
import com.ziracode.madmovil.data.dto.Envelope
import com.ziracode.madmovil.domain.LineColors
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stop detail, timetable, transfers and catalogues from real captures (invariants only). */
class StopMapperTest {

    private fun <T> envelope(name: String, serializer: KSerializer<T>): Envelope<T> =
        ApiClient.JSON.decodeFromString(Envelope.serializer(serializer), Fixtures.read(name))

    private val palette by lazy {
        StopMapper.palette(
            envelope("emt_lines", EmtLinesDto.serializer()).data,
            envelope("crtm_lines", CrtmLinesDto.serializer()).data,
        )
    }

    @Test
    fun emtStopDetailHasOneRowPerLineWithItsHeadsign() {
        val info = StopMapper.emtStopInfo(envelope("emt_detail_62", EmtStopDetailDto.serializer()).data!!)
        assertEquals("62", info.stopId)
        assertTrue(info.name.isNotBlank())
        assertNotNull(info.position)
        assertTrue(info.lines.isNotEmpty())
        assertEquals(info.lines.size, info.lines.map { it.label }.distinct().size)
        info.lines.forEach { line ->
            assertTrue("headsign of ${line.label}", line.headsign.isNotBlank())
            line.minFreqMin?.let { assertTrue(it > 0) }
        }
    }

    @Test
    fun windowScheduleIsSortedAndTyped() {
        val env = envelope("crtm_schedule_07301", CrtmScheduleDto.serializer())
        val schedule = StopMapper.schedule(env.data!!, env.message)
        assertEquals(120, schedule.windowMin)
        assertFalse(schedule.noScheduleData)
        assertEquals(schedule.departures.sortedBy { it.departureAt }, schedule.departures)
        schedule.departures.forEach { assertEquals(Network.INTERURBAN, it.network) }
    }

    @Test
    fun dayScheduleCoversTheWholeDay() {
        val env = envelope("crtm_schedule_07301_date", CrtmScheduleDto.serializer())
        val schedule = StopMapper.schedule(env.data!!, env.message)
        assertNull(schedule.windowMin)
        assertNotNull(schedule.date)
        assertTrue(schedule.departures.size > 20)
        assertEquals(schedule.departures.sortedBy { it.departureAt }, schedule.departures)
    }

    @Test
    fun metroWithoutTimetablesIsFlagged() {
        val env = envelope("crtm_schedule_4_12", CrtmScheduleDto.serializer())
        val schedule = StopMapper.schedule(env.data!!, env.message)
        assertTrue(schedule.noScheduleData)
        assertTrue(schedule.departures.isEmpty())
    }

    @Test
    fun connectionsListNearbyStops() {
        val emt = StopMapper.connections(envelope("connections_emt_62", ConnectionsDto.serializer()).data!!)
        assertTrue(emt.stops.isNotEmpty())
        assertTrue(emt.stops.all { it.stop is StopRef.Emt && it.distanceM in 0..300 })
        assertEquals(emt.stops.sortedBy { it.distanceM }, emt.stops)

        val ml = StopMapper.connections(envelope("connections_crtm_10_1", ConnectionsDto.serializer()).data!!)
        assertTrue(ml.stops.isNotEmpty())
        assertTrue(ml.stops.all { it.lines.isNotEmpty() })
        assertTrue(ml.stops.flatMap { it.networks }.none { it == Network.UNKNOWN })
    }

    @Test
    fun catalogueGivesRealLineColours() {
        // Every EMT line in a real board gets a catalogue colour.
        assertNotNull(palette.colorFor("27", Network.EMT))
        // Stop lists spell lines with zeros and direction: 014/2 is line 14.
        assertEquals(palette.colorFor("14", Network.EMT), palette.colorFor("014/2", Network.EMT))
        // 001 is a real label of its own.
        assertNotNull(palette.colorFor("001", Network.EMT))
        // Metro line 1 and light rail come from the CRTM catalogue.
        assertEquals(0x2DBEF0, palette.colorFor("1", Network.METRO))
        assertEquals(0x3A7DDA, palette.colorFor("ML1", Network.LIGHT_RAIL))
        assertEquals(0x952585, palette.colorFor("C3", Network.CERCANIAS))
    }

    @Test
    fun everyCatalogueChipIsReadable() {
        val crtm = envelope("crtm_lines", CrtmLinesDto.serializer()).data!!.lines
        crtm.forEach { line ->
            val chip = LineColors.chip(line.label, Network.fromApi(line.network), palette)
            assertTrue("${line.network} ${line.label}", LineColors.contrastRatio(chip.background, chip.text) >= 4.5)
        }
        envelope("emt_lines", EmtLinesDto.serializer()).data!!.lines.forEach { line ->
            val chip = LineColors.chip(line.label, Network.EMT, palette)
            assertTrue("emt ${line.label}", LineColors.contrastRatio(chip.background, chip.text) >= 4.5)
        }
    }

    @Test
    fun emtLabelsAreShownWithoutZerosOrDirection() {
        val known = palette.emtLabels
        assertEquals("14", LinePalette.emtDisplayLabel("014/2", known))
        assertEquals("001", LinePalette.emtDisplayLabel("001/2", known))
        assertEquals("N24", LinePalette.emtDisplayLabel("N24", known))
        assertEquals("7", LinePalette.emtDisplayLabel("007/1", emptySet()))
    }

    @Test
    fun ambiguousCrtmLabelsFallBackToTheNetworkTone() {
        val p = LinePalette.build(
            emptyList(),
            listOf(
                LinePalette.CrtmLine(Network.URBAN, "1", "E60003"),
                LinePalette.CrtmLine(Network.URBAN, "1", "123456"),
                LinePalette.CrtmLine(Network.URBAN, "2", "E60003"),
                LinePalette.CrtmLine(Network.URBAN, "2", "E60003"),
            ),
        )
        assertNull(p.colorFor("1", Network.URBAN))
        assertEquals(0xE60003, p.colorFor("2", Network.URBAN))
        assertNull(p.colorFor("2", Network.METRO))
    }
}
