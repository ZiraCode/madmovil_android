package com.ziracode.madmovil.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ArrivalGroupsTest {

    private val now = Instant.parse("2026-12-14T08:00:00Z")

    private fun a(line: String, dest: String?, min: Long, canceled: Boolean = false, beyond: Boolean = false) = Arrival(
        line = line,
        network = Network.METRO,
        destination = dest,
        estimatedAt = now.plusSeconds(min * 60),
        realtime = true,
        canceled = canceled,
        beyondHorizon = beyond,
    )

    @Test
    fun sameLineTwoDirectionsAreTwoRows() {
        val groups = ArrivalGroups.of(
            listOf(a("1", "Pinar", 2), a("1", "Valdecarros", 4), a("1", "Pinar", 6), a("1", "Valdecarros", 9)),
            now,
        )
        assertEquals(listOf("Pinar", "Valdecarros"), groups.map { it.destination })
        assertEquals(listOf(2L, 6L), groups[0].arrivals.map { it.minutesUntil(now) })
    }

    @Test
    fun groupsAreOrderedBySoonestAndCapped() {
        val groups = ArrivalGroups.of(
            listOf(a("2", "Rosas", 5), a("1", "Pinar", 2), a("3", "Moncloa", 8), a("4", "Pitis", 1)),
            now,
        )
        assertEquals(listOf("4", "1", "2"), groups.map { it.line })
    }

    @Test
    fun destinationCaseAndSpacesDoNotSplitRows() {
        val groups = ArrivalGroups.of(listOf(a("27", "Embajadores ", 3), a("27", "EMBAJADORES", 11)), now)
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].arrivals.size)
    }

    @Test
    fun cancelledGoneAndOtherLinesAreLeftOut() {
        val groups = ArrivalGroups.of(
            listOf(a("27", "Embajadores", 3, canceled = true), a("27", "Embajadores", -2), a("150", "Cortijo", 8), a("27", "Embajadores", 11)),
            now,
            lines = listOf("27"),
        )
        assertEquals(1, groups.size)
        assertEquals(listOf(11L), groups[0].arrivals.map { it.minutesUntil(now) })
    }

    @Test
    fun beyondHorizonGoesLast() {
        val groups = ArrivalGroups.of(listOf(a("27", "Embajadores", 0, beyond = true), a("150", "Cortijo", 30)), now)
        assertEquals(listOf("150", "27"), groups.map { it.line })
        assertTrue(groups[1].next.beyondHorizon)
    }
}
