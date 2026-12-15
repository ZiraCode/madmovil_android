package com.ziracode.madmovil.ui.common

import androidx.core.view.isVisible
import com.ziracode.madmovil.R
import com.ziracode.madmovil.databinding.ItemRecentBinding
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Recent

/** Binds an `item_recent` row (search screen and empty favourites). */
object RecentRow {

    fun bind(b: ItemRecentBinding, recent: Recent, palette: LinePalette, first: Boolean, last: Boolean, onClick: (Recent) -> Unit) {
        val context = b.root.context
        val network = recent.networkOrUnknown
        CardGroups.shape(b.card, first, last)
        b.mode.root.isVisible = recent.isStop
        b.lineChip.isVisible = !recent.isStop
        b.title.text = Display.place(recent.name)
        val family = Display.networkNameOrCrtm(context, network)
        if (recent.isStop) {
            ModeIcon.paint(b.mode.root, network)
            b.subtitle.text = family
            b.card.contentDescription = "${recent.name}, $family"
        } else {
            val label = recent.label.orEmpty()
            Display.paintLineChip(b.lineChip, Display.lineLabel(label, network, palette), network, palette)
            b.subtitle.text = family
            b.card.contentDescription = "${context.getString(R.string.line_a11y, label)}, ${recent.name}, $family"
        }
        b.card.setOnClickListener { onClick(recent) }
    }
}
