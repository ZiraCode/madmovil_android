package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.data.dto.CrtmLinesDto
import com.ziracode.madmovil.data.dto.EmtLinesDto
import com.ziracode.madmovil.domain.LinePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * The two line catalogues (/lines and /crtm/lines): two calls give every
 * line colour and name. Kept on disk for 7 days (colours change rarely,
 * same TTL as the web); an expired copy is still used if the network fails.
 */
class LineCatalog(
    private val api: ApiClient,
    private val file: File,
    private val clock: () -> Instant = Instant::now,
) {

    @Serializable
    private data class Stored(
        val savedAt: String,
        val emt: EmtLinesDto? = null,
        val crtm: CrtmLinesDto? = null,
    )

    private val lock = Mutex()
    private var stored: Stored? = null

    private val _palette = MutableStateFlow(LinePalette.EMPTY)
    val palette: StateFlow<LinePalette> = _palette.asStateFlow()

    /** Last reload asked by [ensureKnows]: at most one an hour. */
    private var lastUnknownReload: Instant? = null

    /** Loads the catalogue once per TTL: disk first, network when missing or expired. */
    suspend fun ensureLoaded() = lock.withLock {
        val current = stored ?: readFile()?.also(::publish)
        if (current != null && isFresh(current)) return@withLock
        fetch(current)
    }

    /**
     * A stop names CRTM lines the stored copy does not have (a line added this
     * week): reload it before the TTL, once an hour at most.
     */
    suspend fun ensureKnows(crtmLabels: Collection<String>) = lock.withLock {
        val current = stored ?: readFile()?.also(::publish) ?: return@withLock
        val known = current.crtm?.lines.orEmpty().mapTo(HashSet()) { it.label }
        if (crtmLabels.all { it in known }) return@withLock
        val now = clock()
        if (lastUnknownReload?.let { Duration.between(it, now) < UNKNOWN_RELOAD_INTERVAL } == true) return@withLock
        lastUnknownReload = now
        fetch(current)
    }

    private suspend fun fetch(current: Stored?) {
        val emt = api.get(listOf("lines"), EmtLinesDto.serializer())
        val crtm = api.get(listOf("crtm", "lines"), CrtmLinesDto.serializer())
        val emtData = (emt as? ApiResult.Success)?.data ?: current?.emt
        val crtmData = (crtm as? ApiResult.Success)?.data ?: current?.crtm
        if (emt is ApiResult.Success || crtm is ApiResult.Success) {
            // Only a fully fresh pair renews the date; a half failure retries next time.
            val savedAt = if (emt is ApiResult.Success && crtm is ApiResult.Success) clock() else Instant.EPOCH
            val next = Stored(savedAt.toString(), emtData, crtmData)
            publish(next)
            writeFile(next)
        }
    }

    /** EMT catalogue line by label (names for M3/M4), if loaded. */
    fun emtLines(): List<com.ziracode.madmovil.data.dto.EmtLineDto> = stored?.emt?.lines.orEmpty()

    /** CRTM catalogue, if loaded. */
    fun crtmLines(): List<com.ziracode.madmovil.data.dto.CrtmLineSummaryDto> = stored?.crtm?.lines.orEmpty()

    private fun publish(value: Stored) {
        stored = value
        _palette.value = StopMapper.palette(value.emt, value.crtm)
    }

    private fun isFresh(value: Stored): Boolean {
        val savedAt = ArrivalMapper.parseInstant(value.savedAt) ?: return false
        return Duration.between(savedAt, clock()) < TTL
    }

    private suspend fun readFile(): Stored? = withContext(Dispatchers.IO) {
        try {
            if (file.exists()) ApiClient.JSON.decodeFromString(Stored.serializer(), file.readText()) else null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private suspend fun writeFile(value: Stored) = withContext(Dispatchers.IO) {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(ApiClient.JSON.encodeToString(Stored.serializer(), value))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: IOException) {
            // Without disk the palette still works for this session.
        }
    }

    companion object {
        val TTL: Duration = Duration.ofDays(7)
        val UNKNOWN_RELOAD_INTERVAL: Duration = Duration.ofHours(1)
    }
}
