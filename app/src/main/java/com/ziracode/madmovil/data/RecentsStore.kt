package com.ziracode.madmovil.data

import android.content.Context
import com.ziracode.madmovil.domain.Recent
import com.ziracode.madmovil.domain.Recents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Last stops and lines opened, on the phone only (no sync; allowBackup=false).
 * Storage names are FROZEN once published: SharedPreferences "recents", key "items".
 */
class RecentsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _items = MutableStateFlow(Recents.decode(prefs.getString(KEY_ITEMS, null)))
    val items: StateFlow<List<Recent>> = _items.asStateFlow()

    fun add(item: Recent) = save(Recents.push(_items.value, item))

    fun clear() = save(emptyList())

    private fun save(list: List<Recent>) {
        _items.value = list
        prefs.edit().putString(KEY_ITEMS, Recents.encode(list)).apply()
    }

    private companion object {
        const val PREFS = "recents"
        const val KEY_ITEMS = "items"
    }
}
