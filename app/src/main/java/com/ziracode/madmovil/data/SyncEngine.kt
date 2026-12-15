package com.ziracode.madmovil.data

import android.content.Context
import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.Favorites
import com.ziracode.madmovil.domain.FavoritesState
import com.ziracode.madmovil.domain.Vault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.Duration
import java.time.Instant

/** Why a sync step failed (the web's VaultErrorCode, plus the rate limit). */
enum class SyncError { NETWORK, NOT_FOUND, EXISTS, CORRUPT, TOO_BIG, FORBIDDEN, RATE_LIMITED, ERROR }

data class SyncStatus(
    val active: Boolean,
    val syncing: Boolean = false,
    val lastSyncAt: Instant? = null,
    val error: SyncError? = null,
)

/** `/api/favorites/vault`: the encrypted blob, authorised by the token derived from the code. */
class VaultClient(private val api: ApiClient) {

    @Serializable
    data class Remote(val payload: String, val nonce: String, val updatedAt: String? = null)

    sealed interface Read {
        data class Found(val remote: Remote) : Read
        data class Failed(val error: SyncError) : Read
    }

    suspend fun get(keys: Vault.Keys): Read =
        when (val r = api.send("GET", PATH, Remote.serializer(), keys.authToken)) {
            is ApiResult.Success -> Read.Found(r.data)
            is ApiResult.Failure -> Read.Failed(errorOf(r))
        }

    suspend fun create(keys: Vault.Keys, sealed: Vault.Sealed, turnstileToken: String): SyncError? =
        write("POST", keys, body(sealed, turnstileToken))

    suspend fun put(keys: Vault.Keys, sealed: Vault.Sealed): SyncError? = write("PUT", keys, body(sealed, null))

    suspend fun delete(keys: Vault.Keys): SyncError? = write("DELETE", keys, null)

    private suspend fun write(method: String, keys: Vault.Keys, json: String?): SyncError? =
        when (val r = api.send(method, PATH, JsonElement.serializer(), keys.authToken, json)) {
            is ApiResult.Success -> null
            is ApiResult.Failure -> errorOf(r)
        }

    private fun body(sealed: Vault.Sealed, turnstileToken: String?): String = buildJsonObject {
        put("payload", JsonPrimitive(sealed.payload))
        put("nonce", JsonPrimitive(sealed.nonce))
        turnstileToken?.let { put("turnstileToken", JsonPrimitive(it)) }
    }.toString()

    private fun errorOf(failure: ApiResult.Failure): SyncError = when (failure) {
        is ApiResult.NotFound -> SyncError.NOT_FOUND
        is ApiResult.RateLimited -> SyncError.RATE_LIMITED
        ApiResult.Offline -> SyncError.NETWORK
        is ApiResult.ServerError -> when (failure.code) {
            409 -> SyncError.EXISTS
            403 -> SyncError.FORBIDDEN
            413 -> SyncError.TOO_BIG
            else -> SyncError.ERROR
        }
        else -> SyncError.ERROR
    }

    private companion object {
        val PATH = listOf("api", "favorites", "vault")
    }
}

/**
 * The sync code and the last sync time. SharedPreferences "sync" (excluded
 * from backups like the favourites): the code is the only key to the copy.
 */
class SyncPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sync", Context.MODE_PRIVATE)

    var code: String?
        get() = prefs.getString(KEY_CODE, null)
        set(value) = prefs.edit().putString(KEY_CODE, value).apply()

    var lastSyncAt: Instant?
        get() = prefs.getString(KEY_LAST, null)?.let { runCatching { Instant.parse(it) }.getOrNull() }
        set(value) = prefs.edit().putString(KEY_LAST, value?.toString()).apply()

    fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val KEY_CODE = "code"
        const val KEY_LAST = "lastSyncAt"
    }
}

/**
 * Keeps the favourites in step with the vault, with the web's rules: every
 * sync reads the remote copy, merges it (savedAt and tombstones) and
 * uploads the result only if it differs. Runs when the app comes to the front (at most every
 * few minutes), 3 s after a local change, and on demand. One at a time.
 */
class SyncEngine(
    private val favorites: FavoritesStore,
    private val client: VaultClient,
    private val prefs: SyncPrefs,
    private val scope: CoroutineScope,
    private val clock: () -> Instant = Instant::now,
) {
    private val mutex = Mutex()
    private var keys: Vault.Keys? = prefs.code?.let(::keysOrNull)
    private var pushJob: Job? = null
    private var lastAttempt: Instant? = null

    private val _status = MutableStateFlow(SyncStatus(active = keys != null, lastSyncAt = prefs.lastSyncAt))
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    init {
        favorites.listener = ::schedulePush
    }

    /** The active code, to show it again and link another device. */
    val code: String? get() = prefs.code

    /** On app start / back to the front: sync unless it was done very recently. */
    fun syncIfStale() {
        if (keys == null) return
        val last = lastAttempt
        if (last != null && Duration.between(last, clock()) < STALE_AFTER) return
        syncNow()
    }

    fun syncNow(): Job = scope.launch { mutex.withLock { sync() } }

    /** Uses an existing code here: the remote copy must exist and open with it. */
    suspend fun activate(code: String): SyncError? = mutex.withLock {
        val candidate = keysOrNull(code) ?: return@withLock SyncError.CORRUPT
        val remote = when (val read = client.get(candidate)) {
            is VaultClient.Read.Failed -> return@withLock read.error
            is VaultClient.Read.Found -> read.remote
        }
        val incoming = decrypt(candidate, remote) ?: return@withLock SyncError.CORRUPT
        prefs.code = code
        keys = candidate
        _status.value = SyncStatus(active = true)
        merge(candidate, incoming)
        _status.value.error.takeIf { it == SyncError.TOO_BIG || it == SyncError.NOT_FOUND }
    }

    /** New vault with the current favourites; returns the code to show once. */
    suspend fun create(turnstileToken: String): Result<String> = mutex.withLock {
        val secret = Vault.generateSecret()
        val newKeys = Vault.deriveKeys(secret)
        val sealed = seal(newKeys) ?: return@withLock Result.failure(SyncFailure(SyncError.TOO_BIG))
        client.create(newKeys, sealed, turnstileToken)?.let { return@withLock Result.failure(SyncFailure(it)) }
        prefs.code = secret
        keys = newKeys
        done()
        Result.success(secret)
    }

    /** Stop syncing on this phone; the remote copy and the favourites stay. */
    fun forget() {
        pushJob?.cancel()
        keys = null
        prefs.clear()
        _status.value = SyncStatus(active = false)
    }

    /** Deletes the remote copy for every device, then forgets the code here. */
    suspend fun deleteRemote(): SyncError? = mutex.withLock {
        val current = keys ?: return@withLock SyncError.NOT_FOUND
        val error = client.delete(current)
        if (error == null || error == SyncError.NOT_FOUND) {
            forget()
            null
        } else {
            error
        }
    }

    class SyncFailure(val error: SyncError) : Exception(error.name)

    private fun schedulePush() {
        if (keys == null) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(PUSH_DEBOUNCE_MS)
            mutex.withLock { sync() }
        }
    }

    private suspend fun sync() {
        val current = keys ?: return
        lastAttempt = clock()
        _status.value = _status.value.copy(syncing = true)
        when (val read = client.get(current)) {
            is VaultClient.Read.Failed -> fail(read.error)
            is VaultClient.Read.Found -> {
                val incoming = decrypt(current, read.remote)
                if (incoming == null) fail(SyncError.CORRUPT) else merge(current, incoming)
            }
        }
    }

    /**
     * Remote into local with the web's rules (newest savedAt wins, removals
     * travel as tombstones), then upload if the remote lacks anything.
     */
    private suspend fun merge(current: Vault.Keys, incoming: FavoritesState) {
        val local = favorites.snapshot()
        val merged = Favorites.merge(local, incoming)
        if (!Favorites.same(local, merged)) favorites.applySynced(merged)
        if (Favorites.same(favorites.snapshot(), incoming)) {
            done()
            return
        }
        val sealed = seal(current) ?: return fail(SyncError.TOO_BIG)
        client.put(current, sealed)?.let { return fail(it) }
        done()
    }

    private fun seal(keys: Vault.Keys): Vault.Sealed? {
        val json = favorites.exportJson()
        if (json.toByteArray(Charsets.UTF_8).size > Vault.MAX_CLEAR_BYTES) return null
        return Vault.seal(keys, json).takeIf { it.payload.length <= Vault.MAX_PAYLOAD_B64_CHARS }
    }

    private fun decrypt(keys: Vault.Keys, remote: VaultClient.Remote) = try {
        Favorites.parseVault(Vault.open(keys, remote.payload, remote.nonce), clock())
    } catch (_: Vault.CorruptVault) {
        null
    } catch (_: Favorites.InvalidBackup) {
        null
    } catch (_: Favorites.UnsupportedVersion) {
        null
    }

    private fun done() {
        val now = clock()
        prefs.lastSyncAt = now
        _status.value = SyncStatus(active = keys != null, lastSyncAt = now)
    }

    private fun fail(error: SyncError) {
        _status.value = _status.value.copy(syncing = false, error = error)
    }

    private fun keysOrNull(code: String): Vault.Keys? = try {
        Vault.deriveKeys(code)
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val PUSH_DEBOUNCE_MS = 3_000L
        val STALE_AFTER: Duration = Duration.ofMinutes(5)
    }
}
