package com.ziracode.madmovil.widget

import android.content.Context
import java.time.Instant

/**
 * Which stop each widget shows (SharedPreferences "widgets", excluded from
 * backups like the rest: widget ids do not survive a reinstall anyway).
 */
class WidgetStore(context: Context) {

    data class Config(val stopId: String, val name: String, val updatedAt: Instant? = null)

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

    fun remove(id: Int) {
        prefs.edit().remove(key(id, STOP)).remove(key(id, NAME)).remove(key(id, UPDATED)).apply()
    }

    private fun key(id: Int, field: String) = "$id.$field"

    private companion object {
        const val PREFS = "widgets"
        const val STOP = "stopId"
        const val NAME = "name"
        const val UPDATED = "updatedAt"
    }
}
