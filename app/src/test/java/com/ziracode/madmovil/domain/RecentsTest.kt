package com.ziracode.madmovil.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentsTest {

    private val sol = Recent.stop(StopRef.Crtm("4_59"), "Sol", Network.METRO)
    private val castilla = Recent.stop(StopRef.Emt("72"), "Plaza de Castilla", Network.EMT)
    private val line27 = Recent.line(Network.EMT, "27", null, "Embajadores - Plaza de Castilla")

    @Test
    fun newestFirstWithoutDuplicates() {
        var list = Recents.push(emptyList(), sol)
        list = Recents.push(list, castilla)
        list = Recents.push(list, sol.copy(name = "Sol (renamed)"))
        assertEquals(listOf("Sol (renamed)", "Plaza de Castilla"), list.map { it.name })
    }

    @Test
    fun stopAndLineWithTheSameTextAreDifferent() {
        val stop27 = Recent.stop(StopRef.Emt("27"), "Parada 27", Network.EMT)
        assertEquals(2, Recents.push(Recents.push(emptyList(), stop27), line27).size)
    }

    @Test
    fun keepsAtMostEight() {
        val list = (1..12).fold(emptyList<Recent>()) { acc, i -> Recents.push(acc, Recent.stop(StopRef.Emt("$i"), "S$i", null)) }
        assertEquals(Recents.MAX, list.size)
        assertEquals("S12", list.first().name)
    }

    @Test
    fun roundTripAndBrokenText() {
        val list = listOf(sol, line27)
        assertEquals(list, Recents.decode(Recents.encode(list)))
        assertTrue(Recents.decode("{broken").isEmpty())
        assertTrue(Recents.decode(null).isEmpty())
    }

    @Test
    fun stopRefKeepsTheFamily() {
        assertEquals(StopRef.Crtm("4_59"), sol.stop)
        assertEquals(Network.METRO, sol.networkOrUnknown)
        assertEquals(Network.UNKNOWN, Recent.stop(StopRef.Crtm("07301"), "X", Network.UNKNOWN).networkOrUnknown)
    }
}
