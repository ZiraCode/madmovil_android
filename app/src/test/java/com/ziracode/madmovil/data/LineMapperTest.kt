package com.ziracode.madmovil.data

import com.ziracode.madmovil.Fixtures
import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.dto.CrtmIncidentsDto
import com.ziracode.madmovil.data.dto.CrtmLineDetailDto
import com.ziracode.madmovil.data.dto.CrtmLineRouteDto
import com.ziracode.madmovil.data.dto.CrtmLineTimetableDto
import com.ziracode.madmovil.data.dto.GeometryDto
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.data.dto.EmtIncidentsDto
import com.ziracode.madmovil.data.dto.EmtRouteDto
import com.ziracode.madmovil.data.dto.EmtTimetableDto
import com.ziracode.madmovil.data.dto.Envelope
import com.ziracode.madmovil.domain.DayType
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Line endpoints from real captures (invariants only). */
class LineMapperTest {

    private fun <T> data(name: String, serializer: KSerializer<T>): T =
        ApiClient.JSON.decodeFromString(Envelope.serializer(serializer), Fixtures.read(name)).data!!

    @Test
    fun emtLineHasBothDirectionsWithStopsAndHours() {
        val route = data("emt_line_route_1", EmtRouteDto.serializer())
        val line = LineMapper.emt(route, data("emt_line_timetable_1", EmtTimetableDto.serializer()), null)
        assertEquals(Network.EMT, line.network)
        assertEquals(2, line.directions.size)
        // toA goes towards nameA: its headsign is nameA.
        assertEquals(route.nameA, line.directions[0].headsign)
        line.directions.forEach { dir ->
            assertTrue(dir.stops.size > 5)
            assertTrue(dir.stops.all { it.stop is StopRef.Emt && it.position != null })
            assertEquals(setOf(DayType.WEEKDAY, DayType.SATURDAY, DayType.HOLIDAY), dir.spans.map { it.dayType }.toSet())
            assertTrue(dir.spans.all { it.first != null && it.last != null && it.minFreqMin != null })
        }
    }

    /** Inside the Comunidad de Madrid (the tiles' bbox): lat/lon not swapped. */
    private fun inMadrid(p: LatLon) = p.latitude in 39.85..41.2 && p.longitude in -4.6..-3.03

    @Test
    fun emtRouteIsDrawnPerDirection() {
        val line = LineMapper.emt(data("emt_line_route_1", EmtRouteDto.serializer()), null, null)
        line.directions.forEach { dir ->
            assertTrue(dir.path.isNotEmpty())
            assertTrue(dir.path.all { it.size >= 2 })
            assertTrue(dir.path.flatten().all(::inMadrid))
            assertTrue(dir.path.sumOf { it.size } > dir.stops.size)
        }
        assertFalse(line.directions[0].path == line.directions[1].path)
    }

    @Test
    fun crtmRouteGoesToTheDirectionWithTheSameId() {
        val detail = data("crtm_line_detail_C3", CrtmLineDetailDto.serializer()).lines.first()
        val route = data("crtm_line_route_8_421", CrtmLineRouteDto.serializer())
        assertEquals("8__421___", route.routeId)
        // Another line's route is never drawn on this one.
        assertTrue(LineMapper.crtm(detail, null, null, route).directions.all { it.path.isEmpty() })

        val mine = route.copy(routeId = detail.routeId)
        val line = LineMapper.crtm(detail, null, null, mine)
        line.directions.forEachIndexed { i, dir ->
            val id = detail.directions.sortedBy { it.id }[i].id
            val expected = mine.directions.firstOrNull { it.id == id }?.geometry?.let(LineMapper::path).orEmpty()
            assertEquals(expected, dir.path)
        }
        val all = mine.directions.mapNotNull { it.geometry }.flatMap(LineMapper::path)
        assertTrue(all.isNotEmpty())
        assertTrue(all.flatten().all(::inMadrid))
    }

    @Test
    fun pathReadsBothGeometryKindsAndSkipsJunk() {
        val json = ApiClient.JSON
        fun geometry(raw: String) = json.decodeFromString(GeometryDto.serializer(), raw)
        assertEquals(
            listOf(listOf(LatLon(40.4, -3.7), LatLon(40.5, -3.6))),
            LineMapper.path(geometry("""{"type":"LineString","coordinates":[[-3.7,40.4],[-3.6,40.5]]}""")),
        )
        val multi = LineMapper.path(
            geometry("""{"type":"MultiLineString","coordinates":[[[-3.7,40.4],["x",1],[-3.6,40.5]],[[-3.5,40.6]],[]]}"""),
        )
        assertEquals(listOf(listOf(LatLon(40.4, -3.7), LatLon(40.5, -3.6))), multi)
        assertTrue(LineMapper.path(geometry("""{"type":"Point","coordinates":[-3.7,40.4]}""")).isEmpty())
    }

    @Test
    fun emtIncidentsAreFilteredByLineAndStripped() {
        val all = data("emt_line_incidents_all", EmtIncidentsDto.serializer())
        val label = all.incidents.first { it.lines.isNotEmpty() }.lines.first()
        val route = data("emt_line_route_1", EmtRouteDto.serializer()).copy(label = label)
        val line = LineMapper.emt(route, null, all)
        assertTrue(line.incidents.isNotEmpty())
        line.incidents.forEach {
            assertFalse(it.description, it.description.contains('<'))
            assertTrue(it.description.isNotBlank())
        }
    }

    @Test
    fun stripHtmlKeepsTextOnly() {
        assertEquals(
            "Line 78 skips stop 5289.\nSee attached.",
            LineMapper.stripHtml("Line 78 skips stop 5289.<br/>See attached.<p><img src='x.png'/></p>"),
        )
    }

    @Test
    fun crtmLineHasOrderedDirectionsAndTimetable() {
        val detail = data("crtm_line_detail_C3", CrtmLineDetailDto.serializer())
        val c3 = detail.lines.first { it.routeId == "10T_C3" }
        val line = LineMapper.crtm(c3, null, data("crtm_line_incidents_all", CrtmIncidentsDto.serializer()))
        assertEquals(Network.CERCANIAS, line.network)
        assertEquals(2, line.directions.size)
        assertTrue(line.directions.all { d -> d.stops.isNotEmpty() && d.stops.all { it.stop is StopRef.Crtm } })
        // Incidents of other lines (C9) do not leak into C3.
        assertTrue(line.incidents.isEmpty())
        assertNotNull(line.attribution)

        val ml1 = data("crtm_line_timetable_ML1", CrtmLineTimetableDto.serializer())
        val withTimes = LineMapper.crtm(
            c3.copy(routeId = ml1.lines.first().routeId, network = "ml"),
            ml1,
            null,
        )
        assertTrue(withTimes.directions.all { it.spans.size == 1 && it.spans[0].first != null })
    }

    /** Metro: catalogue mode (noSchedule is an object) plus approximate frequencies per direction. */
    @Test
    fun metroLineHasNoScheduleAndIndicativeFrequencies() {
        val detail = data("crtm_line_detail_metro_1", CrtmLineDetailDto.serializer()).lines.first()
        val timetable = data("crtm_line_timetable_metro_1", CrtmLineTimetableDto.serializer())
        val line = LineMapper.crtm(detail, timetable, null)
        assertEquals(Network.METRO, line.network)
        assertTrue(line.noSchedule)
        assertEquals(2, line.directions.size)
        assertNotNull(line.frequencyFeed)
        line.directions.forEach { dir ->
            assertTrue(dir.spans.isEmpty())
            assertTrue(dir.frequencies.isNotEmpty())
            // Every day of the week is covered once at most.
            val days = dir.frequencies.flatMap { it.days }
            assertEquals(days.size, days.toSet().size)
            dir.frequencies.forEach { pattern ->
                assertTrue(pattern.bands.isNotEmpty())
                assertTrue(pattern.bands.all { it.headwayMin > 0 && it.toMin > it.fromMin })
            }
        }
        // Without the timetable the line still opens, with no frequencies.
        assertTrue(LineMapper.crtm(detail, null, null).directions.all { it.frequencies.isEmpty() })
    }
}
