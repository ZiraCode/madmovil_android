package com.ziracode.madmovil.data

import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.data.dto.FareProductDto
import com.ziracode.madmovil.data.dto.FaresDto
import com.ziracode.madmovil.domain.FareKind
import com.ziracode.madmovil.domain.FareProduct
import com.ziracode.madmovil.domain.FareSheet
import com.ziracode.madmovil.domain.FareSource
import com.ziracode.madmovil.domain.FareUpcoming
import com.ziracode.madmovil.domain.Network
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
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Ticket and pass prices (GET /fares), kept on disk and asked again once a
 * day at most: they change a few times a year, and the server already switches
 * to approved prices on their date. An expired copy is still used if the
 * network fails.
 */
class FareCatalog(
    private val api: ApiClient,
    private val file: File,
    private val clock: () -> Instant = Instant::now,
) {

    @Serializable
    private data class Stored(val savedAt: String, val fares: FaresDto)

    private val lock = Mutex()
    private var stored: Stored? = null

    private val _sheet = MutableStateFlow<FareSheet?>(null)

    /** The sheet as the server sent it; apply [FareSheet.effectiveOn] before showing it. */
    val sheet: StateFlow<FareSheet?> = _sheet.asStateFlow()

    /** Disk first, network when missing or older than a day. */
    suspend fun ensureLoaded() = lock.withLock {
        val current = stored ?: readFile()?.also(::publish)
        if (current != null && isFresh(current)) return@withLock
        val result = api.get(listOf("fares"), FaresDto.serializer())
        if (result is ApiResult.Success) {
            val next = Stored(clock().toString(), result.data)
            publish(next)
            writeFile(next)
        }
    }

    private fun publish(value: Stored) {
        stored = value
        _sheet.value = FareMapper.sheet(value.fares)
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
            // Without disk the prices still work for this session.
        }
    }

    companion object {
        val TTL: Duration = Duration.ofDays(1)
    }
}

/** DTO of GET /fares → domain price sheet. */
object FareMapper {

    /** null when the sheet has no valid date: better no prices than prices of an unknown time. */
    fun sheet(dto: FaresDto): FareSheet? {
        val validFrom = date(dto.validFrom) ?: return null
        return FareSheet(
            validFrom = validFrom,
            reviewedAt = date(dto.reviewedAt),
            sources = dto.sources.map { FareSource(it.id, it.name, it.url) },
            products = dto.products.mapNotNull(::product),
            upcoming = dto.upcoming?.let { up ->
                date(up.validFrom)?.let { FareUpcoming(it, up.sourceId, up.products.mapNotNull(::product)) }
            },
            unknownResolution = dto.freshness?.unknownResolution == true,
            lastCheckedAt = ArrivalMapper.parseInstant(dto.freshness?.lastCheckedAt),
        )
    }

    /** A negative price is a broken row: dropped rather than shown. */
    private fun product(dto: FareProductDto): FareProduct? {
        if (dto.priceCents < 0) return null
        return FareProduct(
            id = dto.id,
            kind = FareKind.fromApi(dto.kind),
            name = dto.name.trim(),
            networks = dto.networks.map(Network::fromApi).filterTo(LinkedHashSet()) { it != Network.UNKNOWN },
            zones = dto.zones?.takeIf { it.isNotEmpty() },
            zoneCount = dto.zoneCount,
            ageMin = dto.ageMin,
            ageMax = dto.ageMax,
            priceCents = dto.priceCents,
            priceMaxCents = dto.priceMaxCents?.takeIf { it > dto.priceCents },
            rule = dto.rule?.trim()?.ifEmpty { null },
            sourceId = dto.sourceId,
            notes = dto.notes?.trim()?.ifEmpty { null },
        )
    }

    private fun date(iso: String?): LocalDate? =
        try {
            iso?.let(LocalDate::parse)
        } catch (_: DateTimeParseException) {
            null
        }
}
