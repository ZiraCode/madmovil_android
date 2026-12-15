package com.ziracode.madmovil.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A stop or line opened lately: the search screen lists them before typing.
 * Only the opened screens are kept, never what was typed.
 */
@Serializable
data class Recent(
    val kind: String,
    /** Stop: its favourite id (`crtm:` prefix for CRTM). Line: `NETWORK:label`. */
    val id: String,
    val name: String,
    /** [Network] name, when known (decides the icon or the chip colour). */
    val network: String? = null,
    val label: String? = null,
    val routeId: String? = null,
) {
    val key: String get() = "$kind:$id"
    val isStop: Boolean get() = kind == STOP
    val stop: StopRef? get() = if (isStop) StopRef.fromFavoriteId(id) else null
    val networkOrUnknown: Network get() = Network.entries.find { it.name == network } ?: Network.UNKNOWN

    companion object {
        const val STOP = "stop"
        const val LINE = "line"

        fun stop(stop: StopRef, name: String, network: Network?) =
            Recent(STOP, stop.favoriteId, name, network?.takeIf { it != Network.UNKNOWN }?.name)

        fun line(network: Network, label: String, routeId: String?, name: String?) =
            Recent(LINE, "${network.name}:$label", name ?: label, network.name, label, routeId)
    }
}

object Recents {
    const val MAX = 8

    private val json = Json { ignoreUnknownKeys = true }

    /** [item] goes first; an older copy of it leaves; at most [MAX]. */
    fun push(list: List<Recent>, item: Recent): List<Recent> =
        (listOf(item) + list.filterNot { it.key == item.key }).take(MAX)

    fun encode(list: List<Recent>): String = json.encodeToString(list)

    fun decode(text: String?): List<Recent> =
        text?.let { runCatching { json.decodeFromString<List<Recent>>(it) }.getOrNull() }.orEmpty().take(MAX)
}
