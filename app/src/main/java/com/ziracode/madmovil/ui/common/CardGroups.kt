package com.ziracode.madmovil.ui.common

import com.google.android.material.card.MaterialCardView
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * Grouped cards of the series: 20 dp on the outer corners of the group and
 * 4 dp where two cards meet, for lists built in code.
 */
object CardGroups {

    fun shape(card: MaterialCardView, first: Boolean, last: Boolean) {
        val density = card.resources.displayMetrics.density
        val top = (if (first) LARGE_DP else SMALL_DP) * density
        val bottom = (if (last) LARGE_DP else SMALL_DP) * density
        card.shapeAppearanceModel = ShapeAppearanceModel.builder()
            .setTopLeftCornerSize(top).setTopRightCornerSize(top)
            .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom)
            .build()
    }

    private const val LARGE_DP = 20f
    private const val SMALL_DP = 4f
}
