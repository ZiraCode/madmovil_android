package com.ziracode.madmovil.domain

/** A line found by the search box. [id]: EMT lineId or CRTM routeId. */
data class LineResult(
    val network: Network,
    val label: String,
    val id: String?,
    val name: String?,
)

/** A stop found by the search box or near the user. */
data class StopResult(
    val stop: StopRef,
    val name: String,
    val municipality: String?,
    val networks: List<Network>,
    val lines: List<String>,
    /** Only for nearby stops. */
    val distanceM: Int? = null,
    val position: LatLon? = null,
) {
    /** Network to paint the stop's line chips with. */
    val mainNetwork: Network
        get() = networks.firstOrNull() ?: when (stop) {
            is StopRef.Emt -> Network.EMT
            is StopRef.Crtm -> Network.fromCrtmStopCode(stop.code)
        }
}

data class SearchResults(
    val query: String,
    val lines: List<LineResult>,
    val stops: List<StopResult>,
    val totalLines: Int,
    val totalStops: Int,
    /** A data family (EMT or CRTM) was down: results are partial. */
    val degraded: Boolean,
)
