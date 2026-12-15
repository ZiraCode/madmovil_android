package com.ziracode.madmovil.widget

import android.content.Context
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.Network
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Which stop each widget shows, and the arrivals of its last update so it can
 * be redrawn without the network when a countdown runs out (SharedPreferences
 * "widgets", excluded from backups like the rest: widget ids do not survive a
 * reinstall anyway).
 */
class WidgetStore(context: Context) {

    data class Config(val stopId: String, val name: String, val updatedAt: Instant? = null)

    /** The arrivals of the last update, in order, and whether they were live. */
    data class Snapshot(val arrivals: List<Arrival>, val realtime: Boolean)

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(id: Int): Config? {
        val stopId = prefs.getString(key(id, STOP), null) ?: return null
        return Config(
            stopId = stopId,
            name = prefs.getString(key(id, NAME), null).orEmpty(),
            updatedAt = prefs.getLong(key(id, UPDATED), 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        )
    }

    fun put(id: Int, config: Config) {
        prefs.edit()
            .putString(key(id, STOP), config.stopId)
            .putString(key(id, NAME), config.name)
            .putLong(key(id, UPDATED), config.updatedAt?.toEpochMilli() ?: 0L)
            .apply()
    }

    fun snapshot(id: Int): Snapshot? {
        val text = prefs.getString(key(id, ARRIVALS), null) ?: return null
        val saved = runCatching { json.decodeFromString(ListSerializer(Saved.serializer()), text) }.getOrNull()
            ?: return null
        return Snapshot(saved.mapNotNull { it.toArrival() }, prefs.getBoolean(key(id, REALTIME), true))
    }

    fun putSnapshot(id: Int, snapshot: Snapshot) {
        val saved = snapshot.arrivals.map(Saved::of)
        prefs.edit()
            .putString(key(id, ARRIVALS), json.encodeToString(ListSerializer(Saved.serializer()), saved))
            .putBoolean(key(id, REALTIME), snapshot.realtime)
            .apply()
    }

    fun remove(id: Int) {
        prefs.edit()
            .remove(key(id, STOP)).remove(key(id, NAME)).remove(key(id, UPDATED))
            .remove(key(id, ARRIVALS)).remove(key(id, REALTIME))
            .apply()
    }

    private fun key(id: Int, field: String) = "$id.$field"

    /** Only what a widget row draws. */
    @Serializable
    private data class Saved(
        val line: String,
        val network: String,
        val destination: String? = null,
        val at: Long,
        val realtime: Boolean = true,
        val beyond: Boolean = false,
    ) {
        fun toArrival(): Arrival? {
            val net = Network.entries.firstOrNull { it.name == network } ?: return null
            return Arrival(
                line = line,
                network = net,
                destination = destination,
                estimatedAt = Instant.ofEpochMilli(at),
                realtime = realtime,
                beyondHorizon = beyond,
            )
        }

        companion object {
            fun of(a: Arrival) = Saved(a.line, a.network.name, a.destination, a.estimatedAt.toEpochMilli(), a.realtime, a.beyondHorizon)
        }
    }

    private companion object {
        const val PREFS = "widgets"
        const val STOP = "stopId"
        const val NAME = "name"
        const val UPDATED = "updatedAt"
        const val ARRIVALS = "arrivals"
        const val REALTIME = "realtime"

        val json = Json { ignoreUnknownKeys = true }
    }
}
