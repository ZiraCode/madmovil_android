package com.ziracode.madmovil.data.dto

import kotlinx.serialization.Serializable

// Mirror of GET /fares (madmovil_server src/data/fares.json).
// Every product field is always present on the server; the defaults only keep
// an older or partial copy on disk readable.

/** `data` of GET /fares. */
@Serializable
data class FaresDto(
    val validFrom: String,
    val reviewedAt: String? = null,
    val currency: String = "EUR",
    val sources: List<FareSourceDto> = emptyList(),
    val products: List<FareProductDto> = emptyList(),
    val upcoming: FareUpcomingDto? = null,
    val freshness: FareFreshnessDto? = null,
    val knownResolutions: List<String> = emptyList(),
)

@Serializable
data class FareSourceDto(
    val id: String,
    val name: String,
    val url: String,
)

@Serializable
data class FareProductDto(
    /** Stable: the server never renames it. */
    val id: String,
    /** single, tenTrips, pass30, passYoung, tourist, supplement or free. */
    val kind: String,
    val name: String,
    /** Network values of the API (emt, metro, ml, urban, interurban, cercanias). */
    val networks: List<String> = emptyList(),
    /** Fare zones where it is valid; null = the whole of its networks. */
    val zones: List<String>? = null,
    /** Number of zones (interurban 10-trip tickets, Cercanías). */
    val zoneCount: Int? = null,
    val ageMin: Int? = null,
    val ageMax: Int? = null,
    val priceCents: Int,
    /** Only for a price range (Metro zone A single until 31/12/2026). */
    val priceMaxCents: Int? = null,
    val rule: String? = null,
    val sourceId: String? = null,
    val notes: String? = null,
)

/** Approved prices not yet in force; the server applies them itself on [validFrom]. */
@Serializable
data class FareUpcomingDto(
    val validFrom: String,
    val sourceId: String? = null,
    val products: List<FareProductDto> = emptyList(),
)

@Serializable
data class FareFreshnessDto(
    val lastCheckedAt: String? = null,
    /** The official gazette has a fare resolution the price sheet does not know yet. */
    val unknownResolution: Boolean = false,
    val detail: String? = null,
)
