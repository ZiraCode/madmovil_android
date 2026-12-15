package com.ziracode.madmovil.data.dto

import kotlinx.serialization.Serializable

// Mirrors of /search, /stops/nearby and /crtm/stops/nearby.

/** `data` of GET /search?q=&lines=&stops=. */
@Serializable
data class SearchDto(
    val query: String = "",
    val lines: SearchGroupDto<SearchLineDto> = SearchGroupDto(),
    val stops: SearchGroupDto<SearchStopDto> = SearchGroupDto(),
    val degraded: List<String> = emptyList(),
)

@Serializable
data class SearchGroupDto<T>(
    val count: Int = 0,
    val returned: Int = 0,
    val results: List<T> = emptyList(),
)

@Serializable
data class SearchLineDto(
    val source: String,
    val network: String,
    val label: String,
    val id: String? = null,
    val name: String? = null,
    val color: String? = null,
    val textColor: String? = null,
    val noSchedule: Boolean = false,
)

@Serializable
data class SearchStopDto(
    val source: String,
    val id: String,
    val name: String = "",
    val municipality: String? = null,
    val lines: List<String> = emptyList(),
    val networks: List<String> = emptyList(),
)

/** `data` of GET /stops/nearby (EMT). */
@Serializable
data class EmtNearbyDto(val count: Int = 0, val stops: List<EmtNearbyStopDto> = emptyList())

@Serializable
data class EmtNearbyStopDto(
    val stopId: String,
    val name: String = "",
    val coordinates: LatLonDto? = null,
    val lines: List<String> = emptyList(),
    val distanceM: Double = 0.0,
)

/** `data` of GET /crtm/stops/nearby. */
@Serializable
data class CrtmNearbyDto(val count: Int = 0, val stops: List<CrtmNearbyStopDto> = emptyList())

@Serializable
data class CrtmNearbyStopDto(
    val code: String,
    val name: String = "",
    val address: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val municipality: String? = null,
    val lines: List<String> = emptyList(),
    val distanceM: Double = 0.0,
    /** Since 2026-12-13 (same as /search): bus stops get theirs from their lines. */
    val networks: List<String> = emptyList(),
)
