package com.ziracode.madmovil.data

import android.content.Context
import com.ziracode.madmovil.domain.DeviceId
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Keeps today's `X-Device-Id` (see [DeviceId]): only the id and its day, no history. */
class DeviceIdStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun current(): String {
        val stored = prefs.getString(KEY_ID, null)?.let { id ->
            prefs.getString(KEY_DAY, null)?.let { day ->
                runCatching { DeviceId.Stored(id, LocalDate.parse(day)) }.getOrNull()
            }
        }
        val now = DeviceId.current(stored, Instant.now()) { UUID.randomUUID().toString() }
        if (now != stored) {
            prefs.edit().putString(KEY_ID, now.id).putString(KEY_DAY, now.day.toString()).apply()
        }
        return now.id
    }

    private companion object {
        const val PREFS_NAME = "device"
        const val KEY_ID = "id"
        const val KEY_DAY = "day"
    }
}
