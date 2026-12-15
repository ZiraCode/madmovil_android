package com.ziracode.madmovil.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * A saved stop, in the web's format (madmovil_web src/lib/favorites.ts) so
 * that files and the encrypted vault move between web and app.
 * [stopId] uses the web convention: EMT ids bare, CRTM codes `crtm:`.
 * [lines] are canonical labels ("150"); empty = every line.
 */
@Serializable
data class Favorite(
    val stopId: String,
    val name: String,
    val alias: String? = null,
    val lines: List<String> = emptyList(),
    val savedAt: String,
) {
    val stop: StopRef get() = StopRef.fromFavoriteId(stopId)
    val title: String get() = alias ?: name
}

/**
 * Tombstone of a removed favourite (the web's RemovedFavorite): it lets the
 * vault merge tell "removed here" from "never had it", so another device
 * that still has the stop does not bring it back.
 */
data class RemovedFavorite(val stopId: String, val removedAt: String)

/** The whole synced state: the list plus its tombstones (the web's VaultDoc). */
data class FavoritesState(
    val favorites: List<Favorite>,
    val removed: List<RemovedFavorite> = emptyList(),
)

/** What an import would do, shown to the user before applying it. */
data class ImportPlan(
    val added: List<Favorite>,
    val replaced: List<Favorite>,
    val unchanged: List<Favorite>,
)

/** Pure rules of the favourites list, ported from the web. */
object Favorites {
    const val FORMAT_VERSION = 1
    const val MAX_LINES_PER_STOP = 20

    /** Imports without savedAt never win the merge against a real local favourite. */
    private const val IMPORT_MISSING_SAVED_AT = "1970-01-01T00:00:00.000Z"

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    class InvalidBackup(message: String) : Exception(message)
    class UnsupportedVersion(val version: String) : Exception("unsupported version $version")

    /** Same shape as JavaScript's toISOString (millisecond precision), which the web parses. */
    private val ISO_MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun timestamp(instant: Instant): String = ISO_MILLIS.format(instant)

    /** Writes nulls (`alias: null`) exactly like the web's JSON.stringify. */
    private val writer = Json { explicitNulls = true; encodeDefaults = true }

    /**
     * Tombstones older than this are dropped: the vault expires after six
     * months without syncing, so an older one can never meet its favourite.
     */
    val TOMBSTONE_MAX_AGE: Duration = Duration.ofDays(183)

    /**
     * Versioned document `{version, favorites, removed?}` (SharedPreferences,
     * vault); with [exportedAt] it is the export file `{version, exportedAt,
     * favorites, removed?}`. `removed` only when there are tombstones, like the web.
     */
    fun encode(
        favorites: List<Favorite>,
        exportedAt: Instant? = null,
        removed: List<RemovedFavorite> = emptyList(),
    ): String {
        val doc = buildJsonObject {
            put("version", JsonPrimitive(FORMAT_VERSION))
            exportedAt?.let { put("exportedAt", JsonPrimitive(timestamp(it))) }
            put("favorites", writer.encodeToJsonElement(ListSerializer(Favorite.serializer()), favorites))
            if (removed.isNotEmpty()) {
                put(
                    "removed",
                    JsonArray(
                        removed.map {
                            buildJsonObject {
                                put("stopId", JsonPrimitive(it.stopId))
                                put("removedAt", JsonPrimitive(it.removedAt))
                            }
                        },
                    ),
                )
            }
        }
        return doc.toString()
    }

    fun encode(state: FavoritesState, exportedAt: Instant? = null): String =
        encode(state.favorites, exportedAt, state.removed)

    /** Reads the stored document, tolerant: anything broken reads as empty. */
    fun decodeStored(raw: String?, now: Instant): FavoritesState = try {
        raw?.let {
            val element = json.parseToJsonElement(it)
            FavoritesState(fromElement(element, timestamp(now)), removedFrom(element, now))
        } ?: FavoritesState(emptyList())
    } catch (_: IllegalArgumentException) {
        FavoritesState(emptyList())
    }

    /**
     * Validates a backup FILE and returns its favourites: accepts the
     * versioned document and the bare legacy array. Its tombstones are
     * ignored: importing never removes anything.
     */
    fun parseBackup(raw: String, allowEmpty: Boolean = false): List<Favorite> {
        val favorites = fromElement(checkedDoc(raw), IMPORT_MISSING_SAVED_AT)
        if (favorites.isEmpty() && !allowEmpty) throw InvalidBackup("no favourites")
        return favorites
    }

    /** The decrypted vault: favourites and tombstones (old ones purged). May be empty. */
    fun parseVault(raw: String, now: Instant): FavoritesState {
        val element = checkedDoc(raw)
        return FavoritesState(fromElement(element, IMPORT_MISSING_SAVED_AT), removedFrom(element, now))
    }

    /**
     * The web's mergeVaultState. Favourites: union by stopId, the newest
     * savedAt wins (ties keep the local one). Tombstones: union by stopId,
     * the newest removedAt wins. A favourite dies when its tombstone is not
     * older than its savedAt, so adding it again after removing revives it.
     * Order: the local list, then the remote newcomers.
     */
    fun merge(local: FavoritesState, remote: FavoritesState): FavoritesState {
        val byStop = LinkedHashMap<String, Favorite>()
        for (f in local.favorites + remote.favorites) {
            val prev = byStop[f.stopId]
            if (prev == null || instant(f.savedAt) > instant(prev.savedAt)) byStop[f.stopId] = f
        }
        val removedByStop = LinkedHashMap<String, RemovedFavorite>()
        for (r in local.removed + remote.removed) {
            val prev = removedByStop[r.stopId]
            if (prev == null || instant(r.removedAt) > instant(prev.removedAt)) removedByStop[r.stopId] = r
        }
        val favorites = byStop.values.filter { f ->
            val tomb = removedByStop[f.stopId]
            tomb == null || instant(f.savedAt) > instant(tomb.removedAt)
        }
        return FavoritesState(favorites, removedByStop.values.toList())
    }

    /** The web's sameVaultState: same favourites and same tombstones, in any order. */
    fun same(a: FavoritesState, b: FavoritesState): Boolean {
        if (!same(a.favorites, b.favorites) || a.removed.size != b.removed.size) return false
        val byStop = b.removed.associate { it.stopId to it.removedAt }
        return a.removed.all { byStop[it.stopId] == it.removedAt }
    }

    /** New favourites go first; adding back a removed stop drops its tombstone. */
    fun add(state: FavoritesState, favorite: Favorite): FavoritesState {
        if (state.favorites.any { it.stopId == favorite.stopId }) return state
        return FavoritesState(listOf(favorite) + state.favorites, state.removed.filterNot { it.stopId == favorite.stopId })
    }

    /** Removing leaves (or renews) a tombstone, so the removal reaches other devices. */
    fun remove(state: FavoritesState, stopId: String, now: Instant): FavoritesState = FavoritesState(
        favorites = state.favorites.filterNot { it.stopId == stopId },
        removed = state.removed.filterNot { it.stopId == stopId } + RemovedFavorite(stopId, timestamp(now)),
    )

    /**
     * Puts back a whole list ("Undo" after removing). The favourites that
     * come back are saved again [now]: their tombstone may already be in the
     * vault, and only a newer savedAt beats it there.
     */
    fun restore(state: FavoritesState, list: List<Favorite>, now: Instant): FavoritesState {
        val present = state.favorites.mapTo(HashSet()) { it.stopId }
        val back = list.filter { it.stopId !in present }.mapTo(HashSet()) { it.stopId }
        val stamp = timestamp(now)
        return FavoritesState(
            favorites = list.map { if (it.stopId in back) it.copy(savedAt = stamp) else it },
            removed = state.removed.filterNot { it.stopId in back },
        )
    }

    /** Drops tombstones past [TOMBSTONE_MAX_AGE]. */
    fun purge(removed: List<RemovedFavorite>, now: Instant): List<RemovedFavorite> {
        val cutoff = now.minus(TOMBSTONE_MAX_AGE)
        return removed.filter { (instantOrNull(it.removedAt) ?: Instant.EPOCH) >= cutoff }
    }

    private fun checkedDoc(raw: String): JsonElement {
        val element = try {
            json.parseToJsonElement(raw.trim())
        } catch (_: IllegalArgumentException) {
            throw InvalidBackup("not JSON")
        }
        val version = when (element) {
            is JsonArray -> 1
            is JsonObject -> (element["version"] as? JsonPrimitive)?.let { if (it.isString) null else it.intOrNull }
                ?: throw UnsupportedVersion(element["version"]?.toString() ?: "?")
            else -> throw InvalidBackup("not a favourites document")
        }
        if (version < 1 || version > FORMAT_VERSION) throw UnsupportedVersion(version.toString())
        return element
    }

    /** Tombstones of a document: valid ones, newest per stop, old ones purged (the web's removedFromDoc). */
    private fun removedFrom(element: JsonElement, now: Instant): List<RemovedFavorite> {
        val list = (element as? JsonObject)?.get("removed") as? JsonArray ?: return emptyList()
        val cutoff = now.minus(TOMBSTONE_MAX_AGE)
        val byStop = LinkedHashMap<String, Pair<RemovedFavorite, Instant>>()
        for (item in list) {
            val obj = item as? JsonObject ?: continue
            val stopId = obj.string("stopId")?.takeIf { it.isNotBlank() } ?: continue
            val removedAt = obj.string("removedAt") ?: continue
            val at = instantOrNull(removedAt) ?: continue
            if (at < cutoff) continue
            val prev = byStop[stopId]
            if (prev == null || at > prev.second) byStop[stopId] = RemovedFavorite(stopId, removedAt) to at
        }
        return byStop.values.map { it.first }
    }

    /** Merge by stopId: the most recent savedAt wins; the existing copy wins ties. */
    fun planImport(current: List<Favorite>, incoming: List<Favorite>): ImportPlan {
        val deduped = LinkedHashMap<String, Favorite>()
        for (f in incoming) {
            val prev = deduped[f.stopId]
            if (prev == null || instant(f.savedAt) > instant(prev.savedAt)) deduped[f.stopId] = f
        }
        val existing = current.associateBy { it.stopId }
        val added = mutableListOf<Favorite>()
        val replaced = mutableListOf<Favorite>()
        val unchanged = mutableListOf<Favorite>()
        for (f in deduped.values) {
            val mine = existing[f.stopId]
            when {
                mine == null -> added += f
                instant(f.savedAt) > instant(mine.savedAt) -> replaced += f
                else -> unchanged += mine
            }
        }
        return ImportPlan(added, replaced, unchanged)
    }

    /** Replaces in place and puts the new ones first, like the web. */
    fun applyImport(current: List<Favorite>, plan: ImportPlan): List<Favorite> {
        val replacements = plan.replaced.associateBy { it.stopId }
        return plan.added + current.map { replacements[it.stopId] ?: it }
    }

    /**
     * Importing a file means wanting those favourites: the tombstones of
     * what it adds or replaces go, so no pending removal hits them later.
     */
    fun applyImport(state: FavoritesState, plan: ImportPlan): FavoritesState {
        val revived = (plan.added + plan.replaced).mapTo(HashSet()) { it.stopId }
        return FavoritesState(applyImport(state.favorites, plan), state.removed.filterNot { it.stopId in revived })
    }

    /**
     * Same favourites regardless of order and of exportedAt (the web's
     * sameFavorites). When in doubt false: pushing too much is safe.
     */
    fun same(a: List<Favorite>, b: List<Favorite>): Boolean {
        if (a.size != b.size) return false
        fun key(f: Favorite) = listOf(f.stopId, f.name, f.alias, f.lines.joinToString("\u0000"), f.savedAt).toString()
        return a.map(::key).sorted() == b.map(::key).sorted()
    }

    /** Arrivals may carry a direction suffix ("150/1"); favourites keep "150". */
    fun matchesLine(arrivalLine: String, label: String): Boolean =
        arrivalLine == label || arrivalLine.startsWith("$label/")

    fun normalizeLines(lines: List<String>): List<String> =
        lines.filter { it.isNotEmpty() }.distinct().take(MAX_LINES_PER_STOP)

    private fun fromElement(element: JsonElement, missingSavedAt: String): List<Favorite> {
        val list = when (element) {
            is JsonArray -> element
            is JsonObject -> element["favorites"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return list.mapNotNull { (it as? JsonObject)?.let { obj -> normalize(obj, missingSavedAt) } }
    }

    private fun normalize(obj: JsonObject, missingSavedAt: String): Favorite? {
        val stopId = obj.string("stopId")?.takeIf { it.isNotBlank() } ?: return null
        val lines = (obj["lines"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            .orEmpty()
        val savedAt = obj.string("savedAt")?.takeIf { isInstant(it) } ?: missingSavedAt
        return Favorite(
            stopId = stopId,
            name = obj.string("name")?.ifEmpty { null } ?: stopId,
            alias = obj.string("alias")?.ifEmpty { null },
            lines = normalizeLines(lines),
            savedAt = savedAt,
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun isInstant(value: String) = instantOrNull(value) != null

    private fun instant(value: String): Instant = instantOrNull(value) ?: Instant.EPOCH

    private fun instantOrNull(value: String): Instant? = try {
        Instant.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }
}
