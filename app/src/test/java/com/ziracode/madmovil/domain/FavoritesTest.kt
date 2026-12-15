package com.ziracode.madmovil.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

/** The web's favourites rules (madmovil_web src/lib/favorites.ts), ported. */
class FavoritesTest {

    private val now = Instant.parse("2026-12-13T10:00:00Z")

    private fun fav(id: String, savedAt: String = "2026-12-01T10:00:00.000Z", name: String = "Stop $id") =
        Favorite(stopId = id, name = name, alias = null, lines = emptyList(), savedAt = savedAt)

    @Test
    fun encodesLikeTheWeb() {
        val json = Json.parseToJsonElement(Favorites.encode(listOf(fav("62"), fav("crtm:07301")))).jsonObject
        assertEquals(1, json["version"]!!.jsonPrimitive.content.toInt())
        assertFalse("local doc has no exportedAt", "exportedAt" in json)
        val first = json["favorites"]!!.jsonArray[0].jsonObject
        assertEquals(JsonNull, first["alias"])
        assertEquals("62", first["stopId"]!!.jsonPrimitive.content)
        assertEquals(setOf("stopId", "name", "alias", "lines", "savedAt"), first.keys)
    }

    @Test
    fun exportCarriesExportedAtInJavaScriptFormat() {
        val json = Json.parseToJsonElement(Favorites.encode(listOf(fav("62")), exportedAt = now)).jsonObject
        assertEquals("2026-12-13T10:00:00.000Z", json["exportedAt"]!!.jsonPrimitive.content)
        assertEquals("2026-12-13T10:00:00.123Z", Favorites.timestamp(Instant.parse("2026-12-13T10:00:00.123456Z")))
    }

    @Test
    fun readsWhatTheWebWrites() {
        val web = """{"version":1,"exportedAt":"2026-12-13T09:00:00.000Z","favorites":[
            {"stopId":"62","name":"Castellana","alias":"Trabajo","lines":["27","27","150"],"savedAt":"2026-12-10T08:00:00.000Z"},
            {"stopId":"crtm:4_12","name":"SOL","alias":null,"lines":[],"savedAt":"2026-12-11T08:00:00.000Z"}]}"""
        val list = Favorites.parseBackup(web)
        assertEquals(2, list.size)
        assertEquals("Trabajo", list[0].title)
        assertEquals(listOf("27", "150"), list[0].lines)
        assertEquals(StopRef.Crtm("4_12"), list[1].stop)
    }

    @Test
    fun acceptsTheLegacyBareArrayAndNormalizes() {
        val list = Favorites.parseBackup("""[{"stopId":"62"},{"stopId":""},{"name":"no id"}]""")
        assertEquals(1, list.size)
        assertEquals("62", list[0].name)
        // No savedAt in an import: 1970, so it never beats a real local favourite.
        assertEquals("1970-01-01T00:00:00.000Z", list[0].savedAt)
    }

    @Test
    fun rejectsBrokenOrFutureBackups() {
        try {
            Favorites.parseBackup("not json")
            fail()
        } catch (_: Favorites.InvalidBackup) {
        }
        try {
            Favorites.parseBackup("""{"version":2,"favorites":[{"stopId":"62"}]}""")
            fail()
        } catch (e: Favorites.UnsupportedVersion) {
            assertEquals("2", e.version)
        }
        try {
            Favorites.parseBackup("""{"version":1,"favorites":[]}""")
            fail()
        } catch (_: Favorites.InvalidBackup) {
        }
        assertTrue(Favorites.parseBackup("""{"version":1,"favorites":[]}""", allowEmpty = true).isEmpty())
    }

    @Test
    fun brokenStorageReadsAsEmpty() {
        assertTrue(Favorites.decodeStored("{broken", now).favorites.isEmpty())
        assertTrue(Favorites.decodeStored(null, now).removed.isEmpty())
    }

    // —— Tombstones (same rules as madmovil_web) ——————————

    private fun tomb(id: String, at: String) = RemovedFavorite(id, at)

    @Test
    fun removedIsWrittenOnlyWhenThereAreTombstones() {
        val plain = Json.parseToJsonElement(Favorites.encode(FavoritesState(listOf(fav("62"))))).jsonObject
        assertFalse("removed" in plain)
        val state = FavoritesState(listOf(fav("62")), listOf(tomb("70", "2026-12-12T10:00:00.000Z")))
        val json = Json.parseToJsonElement(Favorites.encode(state, exportedAt = now)).jsonObject
        assertEquals(listOf("version", "exportedAt", "favorites", "removed"), json.keys.toList())
        val r = json["removed"]!!.jsonArray[0].jsonObject
        assertEquals("70", r["stopId"]!!.jsonPrimitive.content)
        assertEquals("2026-12-12T10:00:00.000Z", r["removedAt"]!!.jsonPrimitive.content)
        assertEquals(state, Favorites.decodeStored(Favorites.encode(state), now))
    }

    @Test
    fun readsTheWebsTombstonesValidDedupedAndPurged() {
        val web = """{"version":1,"exportedAt":"2026-12-13T09:00:00.000Z","favorites":[],"removed":[
            {"stopId":"62","removedAt":"2026-12-10T08:00:00.000Z"},
            {"stopId":"62","removedAt":"2026-12-11T08:00:00.000Z"},
            {"stopId":"70","removedAt":"not a date"},
            {"stopId":"","removedAt":"2026-12-11T08:00:00.000Z"},
            {"stopId":"80","removedAt":"2026-01-01T00:00:00.000Z"},
            {"stopId":"crtm:4_12","removedAt":"2026-12-12T08:00:00.000Z"}]}"""
        val state = Favorites.parseVault(web, now)
        assertTrue(state.favorites.isEmpty())
        assertEquals(
            listOf(tomb("62", "2026-12-11T08:00:00.000Z"), tomb("crtm:4_12", "2026-12-12T08:00:00.000Z")),
            state.removed,
        )
        // An old vault without "removed" has no tombstones; a file import ignores them.
        assertTrue(Favorites.parseVault("""{"version":1,"favorites":[]}""", now).removed.isEmpty())
        assertEquals(1, Favorites.parseBackup("""{"version":1,"favorites":[{"stopId":"62"}],"removed":[{"stopId":"62","removedAt":"2026-12-12T08:00:00.000Z"}]}""").size)
    }

    @Test
    fun aRemovalOnOneDeviceIsNotUndoneByAnotherThatStillHasIt() {
        // The bug: A removes 62; B still has it; B's merge must drop it, not push it back.
        val phoneA = Favorites.remove(FavoritesState(listOf(fav("62"), fav("70"))), "62", now)
        val phoneB = FavoritesState(listOf(fav("62"), fav("70")))
        val mergedB = Favorites.merge(phoneB, phoneA)
        assertEquals(listOf("70"), mergedB.favorites.map { it.stopId })
        assertEquals(listOf(tomb("62", "2026-12-13T10:00:00.000Z")), mergedB.removed)
        // And A, reading B's old copy, does not get it back either.
        assertEquals(listOf("70"), Favorites.merge(phoneA, phoneB).favorites.map { it.stopId })
    }

    @Test
    fun addingAgainAfterTheRemovalRevivesIt() {
        val removedThere = FavoritesState(emptyList(), listOf(tomb("62", "2026-12-12T00:00:00.000Z")))
        val addedLaterHere = FavoritesState(listOf(fav("62", "2026-12-13T00:00:00.000Z")))
        val merged = Favorites.merge(addedLaterHere, removedThere)
        assertEquals(listOf("62"), merged.favorites.map { it.stopId })
        // The tombstone travels on (older than the favourite: harmless), like the web.
        assertEquals(1, merged.removed.size)
        // Saved at the very instant of the removal: the removal wins.
        val tie = FavoritesState(listOf(fav("62", "2026-12-12T00:00:00.000Z")))
        assertTrue(Favorites.merge(tie, removedThere).favorites.isEmpty())
    }

    @Test
    fun mergeUnitesBothSidesKeepingTheNewest() {
        val local = FavoritesState(
            listOf(fav("62", "2026-12-05T00:00:00.000Z", name = "local"), fav("70", "2026-12-05T00:00:00.000Z", name = "local tie")),
            listOf(tomb("80", "2026-12-01T00:00:00.000Z")),
        )
        val remote = FavoritesState(
            listOf(
                fav("99"),
                fav("70", "2026-12-05T00:00:00.000Z", name = "remote tie"),
                fav("62", "2026-12-06T00:00:00.000Z", name = "remote newer"),
            ),
            listOf(tomb("80", "2026-12-03T00:00:00.000Z"), tomb("81", "2026-12-02T00:00:00.000Z")),
        )
        val merged = Favorites.merge(local, remote)
        assertEquals(listOf("62", "70", "99"), merged.favorites.map { it.stopId })
        assertEquals(listOf("remote newer", "local tie"), merged.favorites.take(2).map { it.name })
        assertEquals(listOf(tomb("80", "2026-12-03T00:00:00.000Z"), tomb("81", "2026-12-02T00:00:00.000Z")), merged.removed)
    }

    @Test
    fun sameStateLooksAtTombstonesToo() {
        val a = FavoritesState(listOf(fav("62"), fav("70")), listOf(tomb("80", "2026-12-01T00:00:00.000Z"), tomb("81", "2026-12-02T00:00:00.000Z")))
        assertTrue(Favorites.same(a, FavoritesState(a.favorites.reversed(), a.removed.reversed())))
        assertFalse(Favorites.same(a, a.copy(removed = a.removed.take(1))))
        assertFalse(Favorites.same(a, a.copy(removed = listOf(a.removed[0], tomb("81", "2026-12-09T00:00:00.000Z")))))
    }

    @Test
    fun addRemoveAndUndoKeepTheTombstonesRight() {
        val start = FavoritesState(listOf(fav("62"), fav("70")))
        val removed = Favorites.remove(start, "62", now)
        assertEquals(listOf("70"), removed.favorites.map { it.stopId })
        assertEquals(listOf(tomb("62", "2026-12-13T10:00:00.000Z")), removed.removed)
        // Removing again renews the tombstone instead of duplicating it.
        val later = Instant.parse("2026-12-13T11:00:00Z")
        assertEquals(listOf(tomb("62", "2026-12-13T11:00:00.000Z")), Favorites.remove(removed, "62", later).removed)

        val readded = Favorites.add(removed, fav("62", "2026-12-13T10:05:00.000Z"))
        assertEquals(listOf("62", "70"), readded.favorites.map { it.stopId })
        assertTrue(readded.removed.isEmpty())

        // Undo: the favourite comes back saved now, newer than the tombstone a push
        // may already have taken to the vault, so the next merge keeps it.
        val undone = Favorites.restore(removed, start.favorites, later)
        assertEquals(listOf("62", "70"), undone.favorites.map { it.stopId })
        assertEquals("2026-12-13T11:00:00.000Z", undone.favorites[0].savedAt)
        assertEquals(fav("70"), undone.favorites[1])
        assertTrue(undone.removed.isEmpty())
        assertEquals(listOf("62", "70"), Favorites.merge(undone, removed).favorites.map { it.stopId })
    }

    @Test
    fun importingAFileDropsTheTombstonesOfWhatItBrings() {
        val state = FavoritesState(listOf(fav("70")), listOf(tomb("62", "2026-12-12T00:00:00.000Z"), tomb("80", "2026-12-12T00:00:00.000Z")))
        val plan = Favorites.planImport(state.favorites, listOf(fav("62")))
        val after = Favorites.applyImport(state, plan)
        assertEquals(listOf("62", "70"), after.favorites.map { it.stopId })
        assertEquals(listOf(tomb("80", "2026-12-12T00:00:00.000Z")), after.removed)
    }

    @Test
    fun tombstonesOlderThanSixMonthsArePurged() {
        val kept = tomb("62", "2026-06-14T10:00:00.000Z")
        val gone = tomb("70", "2026-06-13T09:59:59.999Z")
        assertEquals(listOf(kept), Favorites.purge(listOf(kept, gone), now))
    }

    @Test
    fun importMergeKeepsTheMostRecentCopy() {
        val current = listOf(fav("62", "2026-12-05T00:00:00.000Z"), fav("70", "2026-12-05T00:00:00.000Z"))
        val incoming = listOf(
            fav("62", "2026-12-06T00:00:00.000Z", name = "newer"),
            fav("70", "2026-12-05T00:00:00.000Z", name = "tie"),
            fav("99", "2026-12-01T00:00:00.000Z"),
            fav("99", "2026-12-02T00:00:00.000Z", name = "newest dup"),
        )
        val plan = Favorites.planImport(current, incoming)
        assertEquals(listOf("99"), plan.added.map { it.stopId })
        assertEquals("newest dup", plan.added[0].name)
        assertEquals(listOf("newer"), plan.replaced.map { it.name })
        assertEquals(listOf("Stop 70"), plan.unchanged.map { it.name })

        val merged = Favorites.applyImport(current, plan)
        assertEquals(listOf("99", "62", "70"), merged.map { it.stopId })
        assertEquals("newer", merged[1].name)
    }

    @Test
    fun favouriteLinesMatchDirectionSuffixes() {
        assertTrue(Favorites.matchesLine("150/1", "150"))
        assertTrue(Favorites.matchesLine("27", "27"))
        assertFalse(Favorites.matchesLine("1500", "150"))
        assertEquals(20, Favorites.normalizeLines((1..30).map { it.toString() }).size)
    }
}
