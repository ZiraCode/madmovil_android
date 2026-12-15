package com.ziracode.madmovil.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ArrivalAlertTest {

    private val now = Instant.parse("2026-12-13T20:00:00Z")
    private val stop = StopRef.Emt("72")

    private fun bus(minutes: Long, line: String = "27", destination: String? = "PLAZA CASTILLA", canceled: Boolean = false) = Arrival(
        line = line,
        network = Network.EMT,
        destination = destination,
        estimatedAt = now.plus(Duration.ofMinutes(minutes)),
        realtime = true,
        canceled = canceled,
    )

    private fun train(scheduled: String, estimatedMin: Long) = Arrival(
        line = "C3",
        network = Network.CERCANIAS,
        destination = "Aranjuez",
        estimatedAt = now.plus(Duration.ofMinutes(estimatedMin)),
        scheduledAt = Instant.parse(scheduled),
        realtime = true,
    )

    private fun alertFor(arrival: Arrival, threshold: Int = 5) =
        AlertTracker.start(1, stop, "Atocha", arrival, threshold, now)

    @Test
    fun thresholdsOnlyBelowTheTimeLeft() {
        assertEquals(listOf(1, 2, 3, 5, 7), AlertTracker.thresholdsFor(9))
        assertEquals(emptyList<Int>(), AlertTracker.thresholdsFor(1))
        assertFalse(AlertTracker.canAlert(bus(1), now))
        assertFalse(AlertTracker.canAlert(bus(12, canceled = true), now))
        assertTrue(AlertTracker.canAlert(bus(2), now))
    }

    @Test
    fun preferredThresholdKeepsTheLastOneIfItFits() {
        assertEquals(7, AlertTracker.preferredThreshold(12, 7))
        assertEquals(5, AlertTracker.preferredThreshold(12, 15))
        assertEquals(3, AlertTracker.preferredThreshold(4, null))
        assertNull(AlertTracker.preferredThreshold(1, 5))
    }

    @Test
    fun followsTheSameBusWhenItsEstimateMoves() {
        val alert = alertFor(bus(12))
        val step = AlertTracker.step(alert, listOf(bus(4), bus(11), bus(25)), now.plusSeconds(30))
        assertTrue(step is AlertStep.Track)
        assertEquals(now.plus(Duration.ofMinutes(11)), step.alert.estimatedAt)
    }

    @Test
    fun ringsAtTheThreshold() {
        val alert = alertFor(bus(12))
        // Seven minutes later the bus is still due at the same time: 5 minutes left.
        val step = AlertTracker.step(alert, listOf(bus(12)), now.plus(Duration.ofMinutes(7)))
        assertTrue(step is AlertStep.Due)
    }

    @Test
    fun otherLinesAndDestinationsAreNotTheTrackedBus() {
        val alert = alertFor(bus(12))
        val step = AlertTracker.step(alert, listOf(bus(12, line = "5"), bus(12, destination = "EMBAJADORES")), now)
        assertTrue(step is AlertStep.Lost)
    }

    @Test
    fun aBusFarFromTheLastEstimateIsTheNextOneNotOurs() {
        val alert = alertFor(bus(6), threshold = 3)
        // Ours vanished; the next 27 is 9 minutes later than our estimate.
        val step = AlertTracker.step(alert, listOf(bus(15)), now)
        assertTrue(step is AlertStep.Lost)
    }

    @Test
    fun vanishingRightAtTheThresholdStillRings() {
        val alert = alertFor(bus(12))
        val step = AlertTracker.step(alert, emptyList(), now.plus(Duration.ofMinutes(8)))
        assertTrue(step is AlertStep.Due)
    }

    @Test
    fun withoutFreshDataTheLastEstimateDecides() {
        val alert = alertFor(bus(12))
        assertTrue(AlertTracker.step(alert, null, now.plus(Duration.ofMinutes(3))) is AlertStep.Track)
        assertTrue(AlertTracker.step(alert, null, now.plus(Duration.ofMinutes(7))) is AlertStep.Due)
    }

    @Test
    fun aCancelledTripEndsTheAlert() {
        val alert = alertFor(bus(12))
        assertTrue(AlertTracker.step(alert, listOf(bus(12, canceled = true)), now) is AlertStep.Canceled)
    }

    @Test
    fun expiresAfterAnHour() {
        val alert = alertFor(bus(40))
        assertTrue(AlertTracker.step(alert, listOf(bus(40)), now.plus(Duration.ofMinutes(60))) is AlertStep.Expired)
    }

    @Test
    fun aTrainIsFollowedByItsTimetableTimeEvenWithABigDelay() {
        val ours = train("2026-12-13T20:10:00Z", 10)
        val alert = alertFor(ours)
        val delayed = train("2026-12-13T20:10:00Z", 24)
        val next = train("2026-12-13T20:20:00Z", 20)
        val step = AlertTracker.step(alert, listOf(next, delayed), now)
        assertTrue(step is AlertStep.Track)
        assertEquals(delayed.estimatedAt, step.alert.estimatedAt)
    }

    @Test
    fun theRowBellMatchesOnlyTheTrackedBus() {
        val alert = alertFor(bus(12))
        assertTrue(AlertTracker.matches(alert, stop, bus(12), now))
        assertFalse(AlertTracker.matches(alert, stop, bus(30), now))
        assertFalse(AlertTracker.matches(alert, StopRef.Crtm("72"), bus(12), now))
    }

    @Test
    fun nextCheckWakesUpForTheThreshold() {
        val alert = alertFor(bus(12))
        assertEquals(Duration.ofSeconds(30), AlertTracker.nextCheck(alert, now))
        // The threshold is at 7 min (420 s): 40 s before it the period wins, 10 s before it the threshold.
        assertEquals(Duration.ofSeconds(30), AlertTracker.nextCheck(alert, now.plusSeconds(380)))
        assertEquals(Duration.ofSeconds(10), AlertTracker.nextCheck(alert, now.plusSeconds(410)))
        // Rate limited for 2 minutes: wait, but not past the threshold.
        assertEquals(Duration.ofMinutes(2), AlertTracker.nextCheck(alert, now, now.plus(Duration.ofMinutes(2))))
        assertEquals(Duration.ofMinutes(7), AlertTracker.nextCheck(alert, now, now.plus(Duration.ofMinutes(9))))
    }
}
