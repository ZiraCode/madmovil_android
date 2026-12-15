package com.ziracode.madmovil.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** Light, dark or the system's (default). */
enum class ThemeChoice(val key: String, val nightMode: Int) {
    SYSTEM("system", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    LIGHT("light", AppCompatDelegate.MODE_NIGHT_NO),
    DARK("dark", AppCompatDelegate.MODE_NIGHT_YES),
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/**
 * App theme chosen in Settings. Applies to every screen (AppCompat night mode);
 * the home-screen widget and notifications follow the system, as they are drawn
 * by the launcher and System UI.
 * Storage names are FROZEN once published: SharedPreferences "settings", key "theme".
 */
class ThemeStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val choice: ThemeChoice
        get() = ThemeChoice.fromKey(prefs.getString(KEY_THEME, null))

    /** Saves and applies at once: open activities are recreated by AppCompat. */
    fun set(choice: ThemeChoice) {
        prefs.edit().putString(KEY_THEME, choice.key).apply()
        AppCompatDelegate.setDefaultNightMode(choice.nightMode)
    }

    /** Called once from Application.onCreate, before any activity. */
    fun apply() = AppCompatDelegate.setDefaultNightMode(choice.nightMode)

    private companion object {
        const val PREFS = "settings"
        const val KEY_THEME = "theme"
    }
}
