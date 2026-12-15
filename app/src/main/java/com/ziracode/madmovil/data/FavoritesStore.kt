package com.ziracode.madmovil.data

import android.content.Context
import com.ziracode.madmovil.domain.Favorite
import com.ziracode.madmovil.domain.Favorites
import com.ziracode.madmovil.domain.FavoritesState
import com.ziracode.madmovil.domain.ImportPlan
import com.ziracode.madmovil.domain.StopRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

/**
 * Favourites on the phone only. Storage names are FROZEN once published:
 * SharedPreferences "favorites", key "doc", the web's JSON document
 * `{version:1,favorites:[...],removed?:[...]}` (removed = tombstones, so
 * removals reach other devices through the vault). Excluded from backups
 * (allowBackup=false).
 */
class FavoritesStore(context: Context, private val clock: () -> Instant = Instant::now) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private var state: FavoritesState = Favorites.decodeStored(prefs.getString(KEY_DOC, null), clock())

    private val _favorites = MutableStateFlow(state.favorites)
    val favorites: StateFlow<List<Favorite>> = _favorites.asStateFlow()

    /** Called after every change made by the user (the sync engine pushes then). */
    var listener: (() -> Unit)? = null

    fun get(stop: StopRef): Favorite? = state.favorites.firstOrNull { it.stopId == stop.favoriteId }

    fun isFavorite(stop: StopRef): Boolean = get(stop) != null

    /** New favourites go first, like the web. */
    fun add(stop: StopRef, name: String, lines: List<String> = emptyList()) {
        if (isFavorite(stop)) return
        save(Favorites.add(state, Favorite(stop.favoriteId, name, null, Favorites.normalizeLines(lines), now())))
    }

    fun remove(stop: StopRef) {
        if (!isFavorite(stop)) return
        save(Favorites.remove(state, stop.favoriteId, clock()))
    }

    /** Replaces alias and the WHOLE set of lines; renews savedAt so the edit wins merges. */
    fun update(stop: StopRef, alias: String?, lines: List<String>) = saveList(
        state.favorites.map {
            if (it.stopId != stop.favoriteId) {
                it
            } else {
                it.copy(alias = alias?.trim()?.ifEmpty { null }, lines = Favorites.normalizeLines(lines), savedAt = now())
            }
        },
    )

    /** Moves a favourite one place up (-1) or down (+1). */
    fun move(stop: StopRef, delta: Int) {
        val from = state.favorites.indexOfFirst { it.stopId == stop.favoriteId }
        if (from >= 0) moveTo(stop, from + delta)
    }

    /** Puts a favourite at [index] (dropped there after dragging). */
    fun moveTo(stop: StopRef, index: Int) {
        val list = state.favorites.toMutableList()
        val from = list.indexOfFirst { it.stopId == stop.favoriteId }
        if (from < 0 || index !in list.indices || index == from) return
        list.add(index, list.removeAt(from))
        saveList(list)
    }

    fun planImport(incoming: List<Favorite>): ImportPlan = Favorites.planImport(state.favorites, incoming)

    /** A backup file chosen by the user. */
    fun applyImport(plan: ImportPlan) = save(Favorites.applyImport(state, plan))

    /** Puts back a whole list ("Undo" after removing). */
    fun replaceAll(favorites: List<Favorite>) = save(Favorites.restore(state, favorites, clock()))

    /** Favourites and tombstones, for the sync engine. */
    fun snapshot(): FavoritesState = state

    /** The result of a vault merge: no listener call, so no echo push. */
    fun applySynced(merged: FavoritesState) = save(merged, notify = false)

    /** File export and vault payload; both carry the tombstones, like the web. */
    fun exportJson(): String = Favorites.encode(state, exportedAt = clock())

    private fun now(): String = Favorites.timestamp(clock())

    private fun saveList(list: List<Favorite>) = save(state.copy(favorites = list))

    private fun save(next: FavoritesState, notify: Boolean = true) {
        val purged = next.copy(removed = Favorites.purge(next.removed, clock()))
        prefs.edit().putString(KEY_DOC, Favorites.encode(purged)).apply()
        state = purged
        _favorites.value = purged.favorites
        if (notify) listener?.invoke()
    }

    private companion object {
        const val PREFS = "favorites"
        const val KEY_DOC = "doc"
    }
}
