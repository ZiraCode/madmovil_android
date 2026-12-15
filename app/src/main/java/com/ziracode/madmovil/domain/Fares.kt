package com.ziracode.madmovil.domain

import java.time.Instant
import java.time.LocalDate

/** Kinds of ticket of the price sheet, in the order the fares screen shows them. */
enum class FareKind {
    SINGLE,
    TEN_TRIPS,
    PASS_30,
    PASS_YOUNG,
    FREE,
    TOURIST,
    SUPPLEMENT,

    /** A kind this version of the app does not know yet: shown last, never dropped. */
    OTHER,
    ;

    companion object {
        fun fromApi(value: String): FareKind = when (value) {
            "single" -> SINGLE
            "tenTrips" -> TEN_TRIPS
            "pass30" -> PASS_30
            "passYoung" -> PASS_YOUNG
            "free" -> FREE
            "tourist" -> TOURIST
            "supplement" -> SUPPLEMENT
            else -> OTHER
        }
    }
}

/** One ticket or pass with its official name (Spanish, from the API) and price. */
data class FareProduct(
    /** Stable id: the server never renames it. */
    val id: String,
    val kind: FareKind,
    val name: String,
    val networks: Set<Network>,
    /** Fare zones where it is valid; null = the whole of its networks. */
    val zones: List<String>?,
    /** Number of zones (interurban 10-trip tickets, Cercanías). */
    val zoneCount: Int?,
    val ageMin: Int?,
    val ageMax: Int?,
    val priceCents: Int,
    /** Top of a price range (Metro zone A single by number of stations); null = one price. */
    val priceMaxCents: Int?,
    val rule: String?,
    val sourceId: String?,
    val notes: String?,
)

data class FareSource(val id: String, val name: String, val url: String)

/** Approved prices that are not in force yet. */
data class FareUpcoming(
    val validFrom: LocalDate,
    val sourceId: String?,
    /** Only what changes; a product with an existing id replaces it. */
    val products: List<FareProduct>,
)

/** The price sheet the server transcribes from the official resolutions. */
data class FareSheet(
    val validFrom: LocalDate,
    val reviewedAt: LocalDate?,
    val sources: List<FareSource>,
    val products: List<FareProduct>,
    val upcoming: FareUpcoming?,
    /** The official gazette has a fare resolution this sheet does not include yet. */
    val unknownResolution: Boolean,
    val lastCheckedAt: Instant?,
) {
    private val byId: Map<String, FareProduct> = products.associateBy { it.id }

    fun product(id: String): FareProduct? = byId[id]

    fun source(id: String?): FareSource? = id?.let { wanted -> sources.firstOrNull { it.id == wanted } }

    /** The change already approved for this product, if any. */
    fun upcomingFor(id: String): FareProduct? = upcoming?.products?.firstOrNull { it.id == id }

    /**
     * The sheet as it stands on [today] (a Madrid date). The server switches to
     * the upcoming prices on their date, but a copy kept on the phone from the
     * day before must switch too.
     */
    fun effectiveOn(today: LocalDate): FareSheet {
        val next = upcoming ?: return this
        if (today.isBefore(next.validFrom)) return this
        val replacements = next.products.associateBy { it.id }
        val merged = products.map { replacements[it.id] ?: it } +
            next.products.filter { it.id !in byId }
        return copy(validFrom = next.validFrom, products = merged, upcoming = null)
    }
}

/**
 * The single ticket shown in a stop's header: one price, a range (Metro zone A
 * by distance) or "from" the cheapest when several tickets apply (a pole with
 * urban and interurban lines, Cercanías by number of zones).
 */
data class StopFare(
    val minCents: Int,
    val maxCents: Int,
    /** Several tickets: the header says "from" the cheapest. */
    val several: Boolean,
    val productIds: List<String>,
)

/** Sections of the prices screen, in their order. */
enum class FareGroup {
    SINGLE_EMT,
    SINGLE_RAIL,
    SINGLE_BUS,
    SINGLE_CERCANIAS,
    SINGLE_OTHER,
    TEN_TRIPS,
    PASS_30,
    YOUNG_AND_FREE,
    TOURIST,
    SUPPLEMENT,
    OTHER,
}

object Fares {

    /** The ordinary EMT single (the express airport line and TransBus have their own). */
    const val EMT_SINGLE = "emt-single"

    fun group(product: FareProduct): FareGroup = when (product.kind) {
        FareKind.SINGLE -> singleGroup(product.networks)
        FareKind.TEN_TRIPS -> FareGroup.TEN_TRIPS
        FareKind.PASS_30 -> FareGroup.PASS_30
        FareKind.PASS_YOUNG, FareKind.FREE -> FareGroup.YOUNG_AND_FREE
        FareKind.TOURIST -> FareGroup.TOURIST
        FareKind.SUPPLEMENT -> FareGroup.SUPPLEMENT
        FareKind.OTHER -> FareGroup.OTHER
    }

    /** Section of the single tickets of a network (where the screen opens from a stop). */
    fun singleGroup(network: Network): FareGroup = singleGroup(setOf(network))

    private fun singleGroup(networks: Set<Network>): FareGroup = when {
        Network.CERCANIAS in networks -> FareGroup.SINGLE_CERCANIAS
        Network.EMT in networks -> FareGroup.SINGLE_EMT
        Network.METRO in networks || Network.LIGHT_RAIL in networks -> FareGroup.SINGLE_RAIL
        Network.URBAN in networks || Network.INTERURBAN in networks -> FareGroup.SINGLE_BUS
        else -> FareGroup.SINGLE_OTHER
    }

    /** Products by section, sections in screen order, the sheet's order inside; no empty sections. */
    fun groups(sheet: FareSheet): List<Pair<FareGroup, List<FareProduct>>> {
        val byGroup = sheet.products.groupBy(::group)
        return FareGroup.entries.mapNotNull { group -> byGroup[group]?.let { group to it } }
    }

    /**
     * Single ticket for a stop. EMT boards carry no fare ids: every EMT stop
     * takes the EMT single. Cercanías stations carry none on purpose (Renfe
     * zones are not the consortium's): their whole table by number of zones.
     * Other stops: the ids the server computed for the stop; none = no data,
     * never a guess.
     */
    fun forStop(sheet: FareSheet, network: Network, singleFares: List<String>): StopFare? {
        val products = when (network) {
            Network.EMT -> listOfNotNull(
                sheet.product(EMT_SINGLE)
                    ?: sheet.products.firstOrNull { it.kind == FareKind.SINGLE && Network.EMT in it.networks },
            )
            Network.CERCANIAS -> sheet.products.filter { it.kind == FareKind.SINGLE && Network.CERCANIAS in it.networks }
            else -> singleFares.mapNotNull(sheet::product).filter { it.kind == FareKind.SINGLE }
        }
        if (products.isEmpty()) return null
        return StopFare(
            minCents = products.minOf { it.priceCents },
            maxCents = products.maxOf { it.priceMaxCents ?: it.priceCents },
            several = products.size > 1,
            productIds = products.map { it.id },
        )
    }
}
