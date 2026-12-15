package com.ziracode.madmovil.data.dto

import kotlinx.serialization.Serializable

/**
 * Unified envelope of every api.madmovil.es answer:
 * success `{status, message, data, timestamp}`, error `{status, message, timestamp}`.
 * Error messages are stable, in Spanish and meant for the user.
 */
@Serializable
data class Envelope<T>(
    val status: String,
    val message: String = "",
    val data: T? = null,
    val timestamp: String? = null,
)

@Serializable
data class LatLonDto(val latitude: Double, val longitude: Double)
