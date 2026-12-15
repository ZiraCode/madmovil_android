package com.ziracode.madmovil.ui.home

import android.content.Context
import android.view.LayoutInflater
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.ziracode.madmovil.R
import com.ziracode.madmovil.data.FavoritesStore
import com.ziracode.madmovil.databinding.SheetFavoriteEditBinding
import com.ziracode.madmovil.domain.Favorite

/**
 * Bottom sheet to edit a favourite: alias, which lines show on the home
 * screen ([availableLines] come from its last board plus the saved ones)
 * and remove ([onRemove] does it, with its "Undo"). The order is changed
 * by dragging in edit mode.
 */
object FavoriteEditSheet {

    fun show(
        context: Context,
        store: FavoritesStore,
        favorite: Favorite,
        availableLines: List<String>,
        onRemove: (Favorite) -> Unit,
    ) {
        val dialog = BottomSheetDialog(context)
        val b = SheetFavoriteEditBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(b.root)

        b.stopName.text = context.getString(R.string.stop_result_subtitle, favorite.name, favorite.stop.code)
        b.alias.setText(favorite.alias.orEmpty())

        val lines = (availableLines.map { it.substringBefore('/') } + favorite.lines)
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedWith(compareBy<String>({ it.toIntOrNull() == null }, { it.toIntOrNull() ?: 0 }, { it }))
        b.lines.removeAllViews()
        lines.forEach { line ->
            b.lines.addView(
                Chip(context, null, com.google.android.material.R.attr.chipStyle).apply {
                    text = line
                    isCheckable = true
                    isChecked = line in favorite.lines
                    contentDescription = context.getString(R.string.line_a11y, line)
                },
            )
        }
        b.linesLabel.isVisible = lines.isNotEmpty()
        b.linesHint.isVisible = lines.isNotEmpty()
        b.lines.isVisible = lines.isNotEmpty()

        b.remove.setOnClickListener {
            dialog.dismiss()
            onRemove(favorite)
        }
        b.cancel.setOnClickListener { dialog.dismiss() }
        b.save.setOnClickListener {
            val chosen = (0 until b.lines.childCount)
                .map { b.lines.getChildAt(it) as Chip }
                .filter { it.isChecked }
                .map { it.text.toString() }
            store.update(favorite.stop, b.alias.text?.toString(), chosen)
            dialog.dismiss()
        }
        dialog.show()
    }
}
