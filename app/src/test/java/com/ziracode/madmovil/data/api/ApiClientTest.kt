package com.ziracode.madmovil.data.api

import com.ziracode.madmovil.Fixtures
import com.ziracode.madmovil.data.dto.CrtmArrivalsDto
import com.ziracode.madmovil.data.dto.EmtArrivalsDto
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** HTTP status → ApiResult, identity headers, retries and the per-group rate-limit gate. */
class ApiClientTest {

    private val now = Instant.parse("2026-12-13T08:00:00Z")
    private lateinit var server: MockWebServer
    private lateinit var gate: RateLimitGate
    private lateinit var client: ApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        gate = RateLimitGate { now }
        val http = OkHttpClient.Builder()
            .addInterceptor(IdentityInterceptor("MadMovil-Android/test") { "device-uuid" })
            .build()
        client = ApiClient(http, server.url("/"), gate, clock = { now }, retryDelayMs = 0)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun enqueue(code: Int, body: String, vararg headers: Pair<String, String>) {
        server.enqueue(
            MockResponse.Builder().code(code).body(body)
                .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                .build(),
        )
    }

    private fun emtArrivals() = runBlocking {
        client.get(listOf("stops", "arrivals", "62"), EmtArrivalsDto.serializer())
    }

    @Test
    fun successDecodesEnvelopeAndSendsIdentity() {
        enqueue(200, Fixtures.read("emt_arrivals_62"))

        val result = emtArrivals()

        assertTrue(result is ApiResult.Success)
        result as ApiResult.Success
        assertEquals("62", result.data.stopId)
        val request = server.takeRequest()
        assertEquals("/stops/arrivals/62", request.url.encodedPath)
        assertEquals("MadMovil-Android/test", request.headers["User-Agent"])
        assertEquals("device-uuid", request.headers["X-Device-Id"])
    }

    @Test
    fun pathSegmentsAreEncoded() {
        enqueue(200, Fixtures.read("crtm_arrivals_10_1"))
        runBlocking { client.get(listOf("crtm", "stops", "arrivals", "10 1/x"), CrtmArrivalsDto.serializer()) }
        assertEquals("/crtm/stops/arrivals/10%201%2Fx", server.takeRequest().url.encodedPath)
    }

    @Test
    fun notFoundKeepsServerMessage() {
        enqueue(404, Fixtures.read("emt_arrivals_not_found"))
        val result = emtArrivals()
        assertEquals(ApiResult.NotFound("Parada 999999 no disponible actualmente o inexistente"), result)
    }

    @Test
    fun rateLimitBlocksOnlyItsGroupUntilRetryAfter() {
        enqueue(429, """{"status":"error","message":"x","timestamp":"t"}""", "Retry-After" to "30")
        enqueue(200, Fixtures.read("crtm_arrivals_10_1"))

        assertEquals(ApiResult.RateLimited(now.plusSeconds(30)), emtArrivals())
        // Same group (stops): answered without touching the network.
        assertEquals(ApiResult.RateLimited(now.plusSeconds(30)), emtArrivals())
        assertEquals(1, server.requestCount)
        // Another group (crtm) keeps working.
        val crtm = runBlocking { client.get(listOf("crtm", "stops", "arrivals", "10_1"), CrtmArrivalsDto.serializer()) }
        assertTrue(crtm is ApiResult.Success)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun unavailableCarriesRetryAfter() {
        enqueue(503, """{"status":"error","message":"Fuente caída","timestamp":"t"}""", "Retry-After" to "300")
        assertEquals(ApiResult.Unavailable("Fuente caída", now.plusSeconds(300)), emtArrivals())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun serverErrorIsRetriedOnce() {
        enqueue(500, """{"status":"error","message":"boom","timestamp":"t"}""")
        enqueue(200, Fixtures.read("emt_arrivals_62"))
        assertTrue(emtArrivals() is ApiResult.Success)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun serverErrorTwiceIsReported() {
        enqueue(500, "")
        enqueue(502, "")
        assertEquals(ApiResult.ServerError(502, null), emtArrivals())
    }

    @Test
    fun clientErrorIsNotRetried() {
        enqueue(400, """{"status":"error","message":"Parámetro inválido","timestamp":"t"}""")
        assertEquals(ApiResult.ServerError(400, "Parámetro inválido"), emtArrivals())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun brokenContractIsBadResponse() {
        enqueue(200, """{"status":"success","data":{"arrivals":"nope"}}""")
        assertTrue(emtArrivals() is ApiResult.BadResponse)
    }

    @Test
    fun noServerIsOffline() {
        server.close()
        assertEquals(ApiResult.Offline, emtArrivals())
    }
}
