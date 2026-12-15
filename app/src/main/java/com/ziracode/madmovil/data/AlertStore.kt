package com.ziracode.madmovil.data

import android.content.Context
import com.ziracode.madmovil.domain.AlertTracker
import com.ziracode.madmovil.domain.ArrivalAlert
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Arrival alerts in progress, on disk so the service picks them up again if
 * the system restarts it. SharedPreferences "alerts" (excluded from backups
 * like everything else: allowBackup=false); also remembers the last
 * threshold chosen. Same process as the service: the flow feeds the bells
 * of the stop screen.
 */
class AlertStore(context: Context, private val clock: () -> Instant = Instant::now) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _alerts = MutableStateFlow(read())
    val alerts: StateFlow<List<ArrivalAlert>> = _alerts.asStateFlow()

    var lastThreshold: Int?
        get() = prefs.getInt(KEY_THRESHOLD, 0).takeIf { it > 0 }
        set(value) = prefs.edit().putInt(KEY_THRESHOLD, value ?: 0).apply()

    /** Active alerts; drops the ones past their maximum life (a restart after a long kill). */
    fun active(): List<ArrivalAlert> {
        val now = clock()
        val alive = _alerts.value.filter { now.isBefore(it.createdAt.plus(AlertTracker.MAX_DURATION)) }
        if (alive.size != _alerts.value.size) write(alive)
        return alive
    }

    fun isFull(): Boolean = active().size >= AlertTracker.MAX_ACTIVE

    /** A new id, never reused while the app is installed (notification ids). */
    @Synchronized
    fun nextId(): Int {
        val id = prefs.getInt(KEY_NEXT_ID, 1)
        prefs.edit().putInt(KEY_NEXT_ID, if (id >= MAX_ID) 1 else id + 1).apply()
        return id
    }

    fun add(alert: ArrivalAlert) {
        lastThreshold = alert.thresholdMin
        write(_alerts.value.filterNot { it.id == alert.id } + alert)
    }

    /** Keeps the newest estimate, so a restarted service starts from it. */
    fun update(alert: ArrivalAlert) {
        if (_alerts.value.none { it.id == alert.id }) return
        write(_alerts.value.map { if (it.id == alert.id) alert else it })
    }

    fun remove(id: Int) {
        if (_alerts.value.none { it.id == id }) return
        write(_alerts.value.filterNot { it.id == id })
    }

    @Synchronized
    private fun write(list: List<ArrivalAlert>) {
        _alerts.value = list
        prefs.edit().putString(KEY_ACTIVE, json.encodeToString(SERIALIZER, list.map(::stored))).apply()
    }

    private fun read(): List<ArrivalAlert> = runCatching {
        prefs.getString(KEY_ACTIVE, null)?.let { json.decodeFromString(SERIALIZER, it).mapNotNull(::restore) }
    }.getOrNull().orEmpty()

    @Serializable
    private data class Stored(
        val id: Int,
        val stopId: String,
        val stopName: String? = null,
        val line: String,
        val network: String,
        val destination: String? = null,
        val thresholdMin: Int,
        val estimatedAt: String,
        val scheduledAt: String? = null,
        val realtime: Boolean,
        val createdAt: String,
    )

    private fun stored(a: ArrivalAlert) = Stored(
        id = a.id,
        stopId = a.stop.favoriteId,
        stopName = a.stopName,
        line = a.line,
        network = a.network.name,
        destination = a.destination,
        thresholdMin = a.thresholdMin,
        estimatedAt = a.estimatedAt.toString(),
        scheduledAt = a.scheduledAt?.toString(),
        realtime = a.realtime,
        createdAt = a.createdAt.toString(),
    )

    private fun restore(s: Stored): ArrivalAlert? = runCatching {
        ArrivalAlert(
            id = s.id,
            stop = StopRef.fromFavoriteId(s.stopId),
            stopName = s.stopName,
            line = s.line,
            network = runCatching { Network.valueOf(s.network) }.getOrDefault(Network.UNKNOWN),
            destination = s.destination,
            thresholdMin = s.thresholdMin,
            estimatedAt = Instant.parse(s.estimatedAt),
            scheduledAt = s.scheduledAt?.let(Instant::parse),
            realtime = s.realtime,
            createdAt = Instant.parse(s.createdAt),
        )
    }.getOrNull()

    private companion object {
        const val PREFS = "alerts"
        const val KEY_ACTIVE = "active"
        const val KEY_NEXT_ID = "nextId"
        const val KEY_THRESHOLD = "threshold"
        const val MAX_ID = 100_000

        val json = Json { ignoreUnknownKeys = true }
        val SERIALIZER = ListSerializer(Stored.serializer())
    }
}
