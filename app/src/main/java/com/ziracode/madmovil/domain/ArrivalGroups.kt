package com.ziracode.madmovil.domain

import java.time.Duration
import java.time.Instant

/** Arrivals of one line towards one destination, soonest first. */
data class ArrivalGroup(
    val line: String,
    val network: Network,
    val destination: String?,
    val arrivals: List<Arrival>,
) {
    val next: Arrival get() = arrivals.first()
}

/**
 * Groups a board by line and destination, for the compact rows of a
 * favourite: at a metro station "1 → Pinar" and "1 → Valdecarros" are two
 * rows, not two anonymous times.
 */
object ArrivalGroups {

    /** A vehicle that left more than this long ago is gone from the board. */
    private val GONE: Duration = Duration.ofSeconds(30)

    fun of(
        arrivals: List<Arrival>,
        now: Instant,
        lines: List<String> = emptyList(),
        maxGroups: Int = 3,
        perGroup: Int = 2,
    ): List<ArrivalGroup> = arrivals
        .asSequence()
        .filter { !it.canceled }
        .filter { it.beyondHorizon || !it.estimatedAt.isBefore(now.minus(GONE)) }
        .filter { a -> lines.isEmpty() || lines.any { Favorites.matchesLine(a.line, it) } }
        .sortedWith(compareBy<Arrival> { it.beyondHorizon }.thenBy { it.estimatedAt })
        .groupBy { Triple(it.line, it.network, it.destination?.trim()?.lowercase()) }
        .values
        .map { group -> ArrivalGroup(group[0].line, group[0].network, group[0].destination?.trim(), group.take(perGroup)) }
        .take(maxGroups)
        .toList()
}
