package com.ziracode.madmovil.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrequenciesTest {

    @Test
    fun gtfsTimesPastMidnightShowOnTheClock() {
        assertEquals(25 * 60, Frequencies.parseTime("25:00"))
        assertEquals(6 * 60 + 5, Frequencies.parseTime("06:05"))
        assertNull(Frequencies.parseTime("6"))
        assertNull(Frequencies.parseTime("06:75"))
        assertEquals("01:00", Frequencies.clock(25 * 60))
        assertEquals("00:00", Frequencies.clock(24 * 60))
        assertEquals("06:05", Frequencies.clock(6 * 60 + 5))
    }

    @Test
    fun touchingBandsWithTheSameHeadwayMerge() {
        val pattern = Frequencies.pattern(
            listOf(1, 1, 1, 1, 0, 0, 0),
            listOf(
                Triple("06:05", "07:00", 9),
                Triple("07:00", "07:30", 4),
                Triple("07:30", "09:30", 4),
                Triple("09:30", "11:00", 5),
                Triple("22:00", "23:00", 8),
                Triple("23:00", "25:00", 8),
            ),
        )!!
        assertEquals(listOf(0, 1, 2, 3), pattern.days)
        assertEquals(
            listOf(
                FrequencyBand(365, 420, 9),
                FrequencyBand(420, 570, 4),
                FrequencyBand(570, 660, 5),
                FrequencyBand(1320, 1500, 8),
            ),
            pattern.bands,
        )
    }

    @Test
    fun brokenBandsAndEmptyPatternsAreDropped() {
        assertNull(Frequencies.pattern(listOf(0, 0, 0, 0, 0, 0, 0), listOf(Triple("06:00", "07:00", 5))))
        assertNull(Frequencies.pattern(listOf(1, 0, 0, 0, 0, 0, 0), listOf(Triple("07:00", "06:00", 5))))
        val one = Frequencies.pattern(
            listOf(0, 0, 0, 0, 0, 1, 1),
            listOf(Triple("x", "07:00", 5), Triple("07:00", "08:00", 0), Triple("08:00", "09:00", 6)),
        )!!
        assertEquals(listOf(FrequencyBand(480, 540, 6)), one.bands)
    }

    @Test
    fun daysGroupIntoRuns() {
        assertEquals(listOf(0..3), Frequencies.dayRuns(listOf(0, 1, 2, 3)))
        assertEquals(listOf(4..4), Frequencies.dayRuns(listOf(4)))
        assertEquals(listOf(0..1, 4..6), Frequencies.dayRuns(listOf(6, 0, 1, 4, 5)))
    }
}
