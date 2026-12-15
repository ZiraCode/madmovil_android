package com.ziracode.madmovil.data.api

import com.ziracode.madmovil.data.SyncError
import com.ziracode.madmovil.data.VaultClient
import com.ziracode.madmovil.domain.Vault
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** The vault calls: method, Bearer, body, and how the server's answers map to [SyncError]. */
class VaultClientTest {

    private val now = Instant.parse("2026-12-13T08:00:00Z")
    private lateinit var server: MockWebServer
    private lateinit var vault: VaultClient
    private val keys = Vault.deriveKeys("7K3M9QX2C8VJ4RTW1N6PH5BD")
    private val sealed = Vault.Sealed("cGF5bG9hZA==", "AQIDBAUGBwgJCgsM")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val http = OkHttpClient.Builder()
            .addInterceptor(IdentityInterceptor("MadMovil-Android/test") { "device-uuid" })
            .build()
        vault = VaultClient(ApiClient(http, server.url("/"), RateLimitGate { now }, clock = { now }, retryDelayMs = 0))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun enqueue(code: Int, body: String) {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    private fun ok(data: String) = """{"status":"success","message":"ok","data":$data,"timestamp":"2026-12-13T08:00:00.000Z"}"""

    private fun error(message: String) = """{"status":"error","message":"$message","timestamp":"2026-12-13T08:00:00.000Z"}"""

    @Test
    fun getSendsBearerAndReadsTheBlob() {
        enqueue(200, ok("""{"payload":"cGF5bG9hZA==","nonce":"AQIDBAUGBwgJCgsM","updatedAt":"2026-12-13T07:00:00.000Z"}"""))

        val read = runBlocking { vault.get(keys) }

        assertTrue(read is VaultClient.Read.Found)
        assertEquals("cGF5bG9hZA==", (read as VaultClient.Read.Found).remote.payload)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/favorites/vault", request.url.encodedPath)
        assertEquals("Bearer ${keys.authToken}", request.headers["Authorization"])
        assertEquals("device-uuid", request.headers["X-Device-Id"])
    }

    @Test
    fun createPostsPayloadNonceAndTurnstileToken() {
        enqueue(201, ok("""{"updatedAt":"2026-12-13T08:00:00.000Z"}"""))

        assertNull(runBlocking { vault.create(keys, sealed, "turnstile-token") })

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertTrue(request.headers["Content-Type"]!!.startsWith("application/json"))
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("cGF5bG9hZA==", body["payload"]!!.jsonPrimitive.content)
        assertEquals("AQIDBAUGBwgJCgsM", body["nonce"]!!.jsonPrimitive.content)
        assertEquals("turnstile-token", body["turnstileToken"]!!.jsonPrimitive.content)
    }

    @Test
    fun putHasNoTurnstileAndDeleteHasNoBody() {
        enqueue(200, ok("""{"updatedAt":"2026-12-13T08:00:00.000Z"}"""))
        enqueue(200, ok("""{"deleted":true}"""))

        assertNull(runBlocking { vault.put(keys, sealed) })
        assertNull(runBlocking { vault.delete(keys) })

        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertTrue("turnstileToken" !in Json.parseToJsonElement(put.body!!.utf8()).jsonObject)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals(0L, delete.bodySize)
    }

    @Test
    fun serverAnswersMapToSyncErrors() {
        enqueue(404, error("No existe"))
        enqueue(409, error("Ya existe"))
        enqueue(403, error("Turnstile"))
        enqueue(413, error("Grande"))
        enqueue(400, error("Mal"))

        val get = runBlocking { vault.get(keys) }
        assertEquals(SyncError.NOT_FOUND, (get as VaultClient.Read.Failed).error)
        assertEquals(SyncError.EXISTS, runBlocking { vault.create(keys, sealed, "t") })
        assertEquals(SyncError.FORBIDDEN, runBlocking { vault.create(keys, sealed, "t") })
        assertEquals(SyncError.TOO_BIG, runBlocking { vault.put(keys, sealed) })
        assertEquals(SyncError.ERROR, runBlocking { vault.put(keys, sealed) })
    }

    @Test
    fun writesAreNeverRetried() {
        enqueue(500, error("Boom"))
        enqueue(200, ok("{}"))

        assertEquals(SyncError.ERROR, runBlocking { vault.put(keys, sealed) })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun rateLimitFreezesTheVaultGroup() {
        server.enqueue(MockResponse.Builder().code(429).body(error("Despacio")).addHeader("Retry-After", "30").build())

        assertEquals(SyncError.RATE_LIMITED, runBlocking { vault.put(keys, sealed) })
        assertEquals(SyncError.RATE_LIMITED, runBlocking { vault.put(keys, sealed) })
        assertEquals(1, server.requestCount)
    }
}
