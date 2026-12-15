package com.ziracode.madmovil.domain

import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Waiting rules for the API's 429 and 503 answers. */
object RetryPolicy {

    /** Used when a 429/503 comes without a usable Retry-After (the server sends 60). */
    const val DEFAULT_RETRY_AFTER_SEC = 60L

    /** Upper bound, so a wrong header never freezes the app for hours. */
    const val MAX_RETRY_AFTER_SEC = 600L

    /**
     * When to try again after a Retry-After header, which may be seconds
     * (`60`) or an HTTP date. Missing or broken values fall back to the default.
     */
    fun retryAt(header: String?, now: Instant): Instant {
        val value = header?.trim().orEmpty()
        val seconds = value.toLongOrNull()
            ?: parseHttpDate(value)?.let { it.epochSecond - now.epochSecond }
            ?: DEFAULT_RETRY_AFTER_SEC
        return now.plusSeconds(seconds.coerceIn(1, MAX_RETRY_AFTER_SEC))
    }

    private fun parseHttpDate(value: String): Instant? =
        if (value.isEmpty()) {
            null
        } else {
            try {
                ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            } catch (_: DateTimeParseException) {
                null
            }
        }
}
