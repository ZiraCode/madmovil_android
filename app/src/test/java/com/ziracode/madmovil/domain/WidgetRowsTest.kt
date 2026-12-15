package com.ziracode.madmovil.domain

import com.ziracode.madmovil.domain.WidgetRows.Time
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class WidgetRowsTest {

    private val now = Instant.parse("2026-12-15T16:20:00Z")

    private fun a(line: String, sec: Long, beyond: Boolean = false) = Arrival(
        line = line,
        network = Network.EMT,
        destination = "Somewhere",
        estimatedAt = now.plusSeconds(sec),
        realtime = true,
        beyondHorizon = beyond,
    )

    @Test
    fun underAMinuteIsDueNeverACountdown() {
        val rows = WidgetRows.rows(listOf(a("15", 0), a("146", 59), a("2", 60), a("9", 300)), now)
        assertEquals(listOf(Time.Due, Time.Due, Time.Countdown(now.plusSeconds(60))), rows.map { it.time })
    }

    @Test
    fun aDueVehicleStaysAMinuteThenTheNextMovesUp() {
        val arrivals = listOf(a("15", -30), a("146", 120), a("2", 240), a("9", 400))
        assertEquals(listOf("15", "146", "2"), WidgetRows.rows(arrivals, now).map { it.arrival.line })
        assertEquals(Time.Due, WidgetRows.rows(arrivals, now).first().time)
        // 31 s later the 15 is a minute past its time: gone, the 9 comes in.
        val later = now.plusSeconds(31)
        assertEquals(listOf("146", "2", "9"), WidgetRows.rows(arrivals, later).map { it.arrival.line })
    }

    @Test
    fun nextChangeIsTheFirstCountdownReachingItsLastMinuteOrADueRowLeaving() {
        val rows = WidgetRows.rows(listOf(a("15", 20), a("146", 300), a("2", 600)), now)
        // The 15 (due) leaves at +80 s; the 146 turns "Due" at +240 s.
        assertEquals(now.plusSeconds(80), WidgetRows.nextChange(rows))
        val noDue = WidgetRows.rows(listOf(a("146", 300), a("2", 600)), now)
        assertEquals(now.plusSeconds(240), WidgetRows.nextChange(noDue))
    }

    @Test
    fun beyondHorizonNeverExpiresNorSchedules() {
        val rows = WidgetRows.rows(listOf(a("27", -3600, beyond = true)), now)
        assertEquals(listOf(Time.BeyondHorizon), rows.map { it.time })
        assertNull(WidgetRows.nextChange(rows))
    }

    @Test
    fun nothingLeftGivesNoRows() {
        assertEquals(emptyList<WidgetRows.Row>(), WidgetRows.rows(listOf(a("15", -61)), now))
        assertNull(WidgetRows.nextChange(emptyList()))
    }
}
