package com.ziracode.madmovil.ui.fares

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.ziracode.madmovil.databinding.ItemFareBinding
import com.ziracode.madmovil.databinding.ItemInfoCardBinding
import com.ziracode.madmovil.databinding.ItemSectionTitleBinding
import com.ziracode.madmovil.ui.common.CardGroups

/** Rows of the prices screen: section titles, notes, tickets and sources. */
class FaresAdapter(private val onSource: (url: String) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed interface Row {
        data class Title(val text: String) : Row
        data class Note(val text: String) : Row
        data class Fare(
            val name: String,
            val price: String,
            val detail: String?,
            val upcoming: String?,
            val thisStop: Boolean,
            val first: Boolean,
            val last: Boolean,
        ) : Row
        data class Source(val name: String, val host: String, val url: String) : Row
    }

    var rows: List<Row> = emptyList()
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            field = value
            // A few dozen rows that change once a day at most.
            notifyDataSetChanged()
        }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is Row.Title -> TYPE_TITLE
        is Row.Note, is Row.Source -> TYPE_CARD
        is Row.Fare -> TYPE_FARE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_TITLE -> TitleHolder(ItemSectionTitleBinding.inflate(inflater, parent, false))
            TYPE_FARE -> FareHolder(ItemFareBinding.inflate(inflater, parent, false))
            else -> CardHolder(ItemInfoCardBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Title -> (holder as TitleHolder).b.title.text = row.text
            is Row.Note -> (holder as CardHolder).bindNote(row)
            is Row.Source -> (holder as CardHolder).bindSource(row)
            is Row.Fare -> (holder as FareHolder).bind(row)
        }
    }

    private class TitleHolder(val b: ItemSectionTitleBinding) : RecyclerView.ViewHolder(b.root)

    private class FareHolder(val b: ItemFareBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Fare) {
            CardGroups.shape(b.card, row.first, row.last)
            b.thisStop.isVisible = row.thisStop
            b.name.text = row.name
            b.price.text = row.price
            b.detail.isVisible = row.detail != null
            b.detail.text = row.detail
            b.upcoming.isVisible = row.upcoming != null
            b.upcoming.text = row.upcoming
        }
    }

    private inner class CardHolder(val b: ItemInfoCardBinding) : RecyclerView.ViewHolder(b.root) {
        fun bindNote(row: Row.Note) {
            b.title.isVisible = false
            b.body.text = row.text
            b.body.updateTop(0)
            b.link.isVisible = false
        }

        fun bindSource(row: Row.Source) {
            b.title.isVisible = false
            b.body.text = row.name
            b.body.updateTop(0)
            b.link.isVisible = true
            b.link.text = row.host
            b.link.setOnClickListener { onSource(row.url) }
        }
    }

    private fun android.widget.TextView.updateTop(px: Int) {
        val params = layoutParams as ViewGroup.MarginLayoutParams
        if (params.topMargin != px) {
            params.topMargin = px
            layoutParams = params
        }
    }

    private companion object {
        const val TYPE_TITLE = 0
        const val TYPE_FARE = 1
        const val TYPE_CARD = 2
    }
}
