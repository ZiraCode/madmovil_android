package com.ziracode.madmovil.data.api

import java.time.Instant

/**
 * Outcome of an API call. Failures are states of the contract, not
 * exceptions: the UI shows each one in its own way.
 */
sealed interface ApiResult<out T> {

    data class Success<T>(
        val data: T,
        /** User-facing message of the API (Spanish). */
        val message: String,
        /** Envelope timestamp; the device clock if missing. */
        val serverTime: Instant,
    ) : ApiResult<T>

    sealed interface Failure : ApiResult<Nothing>

    /** 404: the stop or line does not exist. */
    data class NotFound(val message: String?) : Failure

    /** 429, or the route group is still cooling down after one. */
    data class RateLimited(val retryAt: Instant) : Failure

    /** 503: the data source or the server artefacts are down. */
    data class Unavailable(val message: String?, val retryAt: Instant) : Failure

    /** 500 after one retry, or any other unexpected status. */
    data class ServerError(val code: Int, val message: String?) : Failure

    /** No connection, or the server did not answer in time. */
    data object Offline : Failure

    /** The answer did not match the contract (a bug, ours or the server's). */
    data class BadResponse(val reason: String) : Failure
}
