package com.ziracode.madmovil.ui.common

import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import kotlin.math.roundToInt

/**
 * Keeps lists and forms to a readable column on wide screens (tablets,
 * foldables): on top of a view's own side padding or margins, the
 * room beyond [MAX_DP] is split between both sides. Phones are untouched.
 * Taken from the window width when the screen is created (a rotation
 * recreates it), so no extra layout pass.
 */
object ReadingWidth {

    const val MAX_DP = 720

    /** Extra space on each side, in pixels: 0 up to [MAX_DP] wide. */
    private fun extra(view: View): Int {
        val res = view.resources
        val spare = res.configuration.screenWidthDp - MAX_DP
        return if (spare <= 0) 0 else (spare / 2f * res.displayMetrics.density).roundToInt()
    }

    /** Scrolling lists and forms: their content moves in, they still scroll edge to edge. */
    fun padding(vararg views: View) {
        for (view in views) {
            val extra = extra(view)
            if (extra == 0) continue
            view.updatePadding(left = view.paddingLeft + extra, right = view.paddingRight + extra)
        }
    }

    /** Cards and bars: the view itself narrows. */
    fun margins(vararg views: View) {
        for (view in views) {
            val extra = extra(view)
            if (extra == 0) continue
            view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                marginStart += extra
                marginEnd += extra
            }
        }
    }
}
