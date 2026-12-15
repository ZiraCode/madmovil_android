package com.ziracode.madmovil.widget

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import com.ziracode.madmovil.MainActivity
import com.ziracode.madmovil.R
import com.ziracode.madmovil.domain.Favorite
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.ui.stop.StopActivity

/**
 * Launcher shortcuts to stops: the favourites opened most (long press on the
 * app icon) and stops pinned to the home screen. The system ranks dynamic
 * shortcuts by the usage we report, so no counter of our own is stored.
 */
object StopShortcuts {

    /** Shortcuts shown on a long press, like the plan says (launchers show 4-5). */
    private const val MAX_DYNAMIC = 4

    /** A favourite stop was opened: it moves up the long-press list. */
    fun opened(context: Context, favorite: Favorite) {
        val info = shortcut(context, favorite.stop, favorite.title)
        try {
            ShortcutManagerCompat.pushDynamicShortcut(context, info)
            trim(context)
        } catch (_: IllegalStateException) {
            // Rate limited by the system (background) or the launcher refuses: not important.
        } catch (_: IllegalArgumentException) {
        }
    }

    /**
     * Keeps the list in step with the favourites: drops removed ones, renames,
     * and seeds the first favourites when there is nothing yet.
     */
    fun sync(context: Context, favorites: List<Favorite>) {
        try {
            val byId = favorites.associateBy { it.stopId }
            val current = ShortcutManagerCompat.getDynamicShortcuts(context)
            val gone = current.map { it.id }.filter { it.removePrefix(ID_PREFIX) !in byId }
            if (gone.isNotEmpty()) ShortcutManagerCompat.removeDynamicShortcuts(context, gone)
            val kept = current.filter { it.id !in gone }
            val renamed = kept.mapNotNull { info ->
                val favorite = byId[info.id.removePrefix(ID_PREFIX)] ?: return@mapNotNull null
                if (info.shortLabel.toString() == favorite.title) null else shortcut(context, favorite.stop, favorite.title, info.rank)
            }
            if (renamed.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(context, renamed)
            if (kept.isEmpty() && favorites.isNotEmpty()) {
                ShortcutManagerCompat.setDynamicShortcuts(
                    context,
                    favorites.take(MAX_DYNAMIC).mapIndexed { rank, f -> shortcut(context, f.stop, f.title, rank) },
                )
            }
        } catch (_: IllegalStateException) {
        } catch (_: IllegalArgumentException) {
        }
    }

    fun canPin(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /**
     * Asks the launcher to pin [stop] to the home screen. Some launchers ask
     * first (Pixel), others add it quietly to any free page (MIUI); [onPinned]
     * is sent once it is really there. False when the launcher refuses.
     */
    fun pin(context: Context, stop: StopRef, name: String, onPinned: IntentSender?): Boolean =
        try {
            ShortcutManagerCompat.requestPinShortcut(context, shortcut(context, stop, name), onPinned)
        } catch (_: IllegalStateException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

    /** Whether [stop] is already on the home screen (launchers ignore a second pin quietly). */
    fun isPinned(context: Context, stop: StopRef): Boolean =
        try {
            ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
                .any { it.id == ID_PREFIX + stop.favoriteId }
        } catch (_: IllegalStateException) {
            false
        }

    private fun trim(context: Context) {
        val extra = ShortcutManagerCompat.getDynamicShortcuts(context)
            .sortedBy { it.rank }
            .drop(MAX_DYNAMIC)
            .map { it.id }
        if (extra.isNotEmpty()) ShortcutManagerCompat.removeDynamicShortcuts(context, extra)
    }

    private fun shortcut(context: Context, stop: StopRef, name: String, rank: Int = 0): ShortcutInfoCompat {
        val label = name.ifBlank { stop.code }
        // Back from the stop goes to the home screen, as from inside the app.
        val home = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        val open = StopActivity.intent(context, stop, name).setAction(Intent.ACTION_VIEW)
        return ShortcutInfoCompat.Builder(context, ID_PREFIX + stop.favoriteId)
            .setShortLabel(label.take(SHORT_LABEL_MAX))
            .setLongLabel(context.getString(R.string.stop_result_subtitle, label, stop.code))
            .setIcon(stopIcon(context))
            .setIntents(arrayOf(home, open))
            .setRank(rank)
            .build()
    }

    @Volatile
    private var icon: IconCompat? = null

    /**
     * The stop icon as a bitmap: MIUI's launcher draws vector resource icons
     * of shortcuts as nothing (label only, and the tap is lost).
     */
    private fun stopIcon(context: Context): IconCompat {
        icon?.let { return it }
        val drawable = ContextCompat.getDrawable(context, R.drawable.ic_shortcut_stop)
            ?: return IconCompat.createWithResource(context, R.drawable.ic_shortcut_stop)
        val size = ShortcutManagerCompat.getIconMaxWidth(context).coerceIn(ICON_MIN_PX, ICON_MAX_PX)
        return IconCompat.createWithBitmap(drawable.toBitmap(size, size)).also { icon = it }
    }

    private const val ICON_MIN_PX = 96
    private const val ICON_MAX_PX = 256
    private const val ID_PREFIX = "stop:"
    private const val SHORT_LABEL_MAX = 25
}
