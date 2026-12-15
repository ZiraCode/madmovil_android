package com.ziracode.madmovil.data.api

import java.time.Instant

/**
 * The server limits 60 requests/minute per route group. After a 429 the
 * whole group waits until Retry-After without touching the network, while
 * the other groups keep working.
 */
class RateLimitGate(private val clock: () -> Instant = Instant::now) {

    private val blockedUntil = mutableMapOf<String, Instant>()

    /** When the group of [path] may be used again, or null if it is free now. */
    @Synchronized
    fun blockedUntil(path: String): Instant? {
        val group = groupOf(path)
        val until = blockedUntil[group] ?: return null
        if (until.isAfter(clock())) return until
        blockedUntil.remove(group)
        return null
    }

    @Synchronized
    fun block(path: String, until: Instant) {
        val group = groupOf(path)
        val current = blockedUntil[group]
        if (current == null || until.isAfter(current)) blockedUntil[group] = until
    }

    companion object {
        /** Route group of the server limiter (madmovil_server src/middleware/rate-limit.ts). */
        fun groupOf(path: String): String {
            val segment = path.trimStart('/').substringBefore('/').substringBefore('?')
            return when (segment) {
                "stops", "lines", "crtm", "search", "connections", "catalog", "admin" -> segment
                "api" -> if (path.startsWith("/api/favorites")) "vault" else "other"
                else -> "other"
            }
        }
    }
}
