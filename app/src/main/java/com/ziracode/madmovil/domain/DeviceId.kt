package com.ziracode.madmovil.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The `X-Device-Id` header: a random UUID that lets the server rate-limit
 * per device when many phones share one mobile IP (CGNAT). It changes every
 * day (Madrid time), so it cannot be used to follow anybody beyond a day.
 */
object DeviceId {

    private val MADRID: ZoneId = ZoneId.of("Europe/Madrid")

    data class Stored(val id: String, val day: LocalDate)

    /** Keeps today's id, or creates a new one when there is none or the day changed. */
    fun current(stored: Stored?, now: Instant, newId: () -> String): Stored {
        val today = now.atZone(MADRID).toLocalDate()
        return if (stored != null && stored.day == today) stored else Stored(newId(), today)
    }
}
