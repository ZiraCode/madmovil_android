package com.ziracode.madmovil.data.api

import com.ziracode.madmovil.data.ArrivalMapper
import com.ziracode.madmovil.data.dto.Envelope
import com.ziracode.madmovil.domain.RetryPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

/**
 * The only door to api.madmovil.es. Decodes the envelope once and turns
 * every HTTP answer into an [ApiResult]:
 * 2xx → Success · 404 → NotFound · 429 → RateLimited (and the route group
 * waits) · 503 → Unavailable · 500 → one retry, then ServerError · I/O → Offline.
 */
class ApiClient(
    private val http: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val gate: RateLimitGate = RateLimitGate(),
    private val clock: () -> Instant = Instant::now,
    private val retryDelayMs: Long = 2_000,
) {

    /** GET [pathSegments] (each one encoded) with [query]; `data` decoded with [serializer]. */
    suspend fun <T> get(
        pathSegments: List<String>,
        serializer: KSerializer<T>,
        query: Map<String, String> = emptyMap(),
    ): ApiResult<T> {
        val url = baseUrl.newBuilder().apply {
            pathSegments.forEach { addPathSegment(it) }
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val path = url.encodedPath

        gate.blockedUntil(path)?.let { return ApiResult.RateLimited(it) }

        val first = execute(url, serializer)
        if (first !is ApiResult.ServerError || first.code !in 500..599) return first
        delay(retryDelayMs + Random.nextLong(retryDelayMs / 2 + 1))
        return execute(url, serializer)
    }

    /**
     * Authenticated call to the favourites vault: [bodyJson] as JSON and a
     * Bearer token. Never cached and never retried (POST is not idempotent);
     * other 4xx come back as [ApiResult.ServerError] with their code.
     */
    suspend fun <T> send(
        method: String,
        pathSegments: List<String>,
        serializer: KSerializer<T>,
        bearer: String,
        bodyJson: String? = null,
    ): ApiResult<T> {
        val url = baseUrl.newBuilder().apply { pathSegments.forEach { addPathSegment(it) } }.build()
        gate.blockedUntil(url.encodedPath)?.let { return ApiResult.RateLimited(it) }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $bearer")
            .cacheControl(CacheControl.Builder().noCache().noStore().build())
            .method(method, bodyJson?.toRequestBody(JSON_MEDIA))
            .build()
        return execute(request, serializer)
    }

    private suspend fun <T> execute(url: HttpUrl, serializer: KSerializer<T>): ApiResult<T> =
        execute(Request.Builder().url(url).get().build(), serializer)

    private suspend fun <T> execute(request: Request, serializer: KSerializer<T>): ApiResult<T> {
        val response = try {
            http.newCall(request).await()
        } catch (_: IOException) {
            return ApiResult.Offline
        }
        return response.use { handle(it, request.url.encodedPath, serializer) }
    }

    private fun <T> handle(response: Response, path: String, serializer: KSerializer<T>): ApiResult<T> {
        val body = try {
            response.body.string()
        } catch (_: IOException) {
            return ApiResult.Offline
        }
        val now = clock()
        return when (response.code) {
            in 200..299 -> decodeSuccess(body, serializer, now)
            404 -> ApiResult.NotFound(errorMessage(body))
            429 -> {
                val retryAt = RetryPolicy.retryAt(response.header("Retry-After"), now)
                gate.block(path, retryAt)
                ApiResult.RateLimited(retryAt)
            }
            503 -> ApiResult.Unavailable(
                errorMessage(body),
                RetryPolicy.retryAt(response.header("Retry-After"), now),
            )
            else -> ApiResult.ServerError(response.code, errorMessage(body))
        }
    }

    private fun <T> decodeSuccess(body: String, serializer: KSerializer<T>, now: Instant): ApiResult<T> =
        try {
            val envelope = JSON.decodeFromString(Envelope.serializer(serializer), body)
            val data = envelope.data
            if (envelope.status != "success" || data == null) {
                ApiResult.BadResponse("status=${envelope.status}, data=${data != null}")
            } else {
                ApiResult.Success(
                    data = data,
                    message = envelope.message,
                    serverTime = ArrivalMapper.parseInstant(envelope.timestamp) ?: now,
                )
            }
        } catch (e: SerializationException) {
            ApiResult.BadResponse(e.message ?: "invalid JSON")
        } catch (e: IllegalArgumentException) {
            ApiResult.BadResponse(e.message ?: "invalid JSON")
        }

    /** The `message` of an error envelope, if the body is one. */
    private fun errorMessage(body: String): String? =
        try {
            JSON.decodeFromString(ERROR_ENVELOPE, body).message.ifBlank { null }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    companion object {
        val JSON = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }

        private val JSON_MEDIA = "application/json".toMediaType()

        private val ERROR_ENVELOPE = Envelope.serializer(kotlinx.serialization.json.JsonElement.serializer())
    }
}

/** Cancellable OkHttp call: cancelling the coroutine cancels the request. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, value, _ -> value.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) continuation.resumeWithException(e)
        }
    })
}
