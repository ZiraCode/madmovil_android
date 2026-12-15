package com.ziracode.madmovil.ui.fares

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.databinding.ActivityFaresBinding
import com.ziracode.madmovil.domain.FareGroup
import com.ziracode.madmovil.domain.FareKind
import com.ziracode.madmovil.domain.FareProduct
import com.ziracode.madmovil.domain.FareSheet
import com.ziracode.madmovil.domain.Fares
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.common.ReadingWidth
import kotlinx.coroutines.launch

/**
 * Prices of every ticket and pass, as the server transcribes them from the
 * official sources. From a stop it opens at that network's single tickets
 * with the stop's own marked.
 */
class FaresActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFaresBinding
    private val adapter = FaresAdapter(::openSource)

    private var loading = false
    private var failed = false

    /** Scroll to the stop's section only on the first render, never after the user moved. */
    private var scrollPending = true

    private val highlighted: Set<String> by lazy {
        intent.getStringArrayExtra(EXTRA_PRODUCTS)?.toSet().orEmpty()
    }

    private val network: Network? by lazy {
        intent.getStringExtra(EXTRA_NETWORK)?.let { name -> Network.entries.firstOrNull { it.name == name } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityFaresBinding.inflate(layoutInflater)
        setContentView(binding.root)
        scrollPending = savedInstanceState == null

        binding.backButton.setOnClickListener { finish() }
        binding.retryButton.setOnClickListener { load() }
        ReadingWidth.padding(binding.list)
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                appGraph.fares.sheet.collect { render() }
            }
        }
        load()
    }

    private fun load() {
        loading = true
        failed = false
        render()
        lifecycleScope.launch {
            appGraph.fares.ensureLoaded()
            loading = false
            failed = appGraph.fares.sheet.value == null
            render()
        }
    }

    private fun render() {
        val sheet = appGraph.fares.sheet.value
        binding.progress.isVisible = sheet == null && loading
        binding.errorGroup.isVisible = sheet == null && failed && !loading
        binding.list.isVisible = sheet != null
        if (sheet == null) return
        val rows = rows(sheet.effectiveOn(Display.madridToday()))
        adapter.rows = rows
        if (scrollPending) {
            scrollPending = false
            target(rows)?.let { (binding.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(it, 0) }
        }
    }

    /** Title of the section with the stop's first ticket, or of its network's singles. */
    private fun target(rows: List<FaresAdapter.Row>): Int? {
        val firstMarked = rows.indexOfFirst { it is FaresAdapter.Row.Fare && it.thisStop }
        val index = if (firstMarked >= 0) {
            (firstMarked downTo 0).firstOrNull { rows[it] is FaresAdapter.Row.Title }
        } else {
            val title = network?.let { groupTitle(Fares.singleGroup(it)) } ?: return null
            rows.indexOfFirst { it is FaresAdapter.Row.Title && it.text == title }.takeIf { it >= 0 }
        }
        return index?.takeIf { it > 0 }
    }

    private fun rows(sheet: FareSheet): List<FaresAdapter.Row> {
        val rows = mutableListOf<FaresAdapter.Row>()
        rows += FaresAdapter.Row.Note(intro(sheet))
        for ((group, products) in Fares.groups(sheet)) {
            rows += FaresAdapter.Row.Title(groupTitle(group))
            if (group == FareGroup.SINGLE_CERCANIAS) rows += FaresAdapter.Row.Note(getString(R.string.fares_cercanias_note))
            products.forEachIndexed { index, product ->
                rows += FaresAdapter.Row.Fare(
                    name = product.name,
                    price = price(product),
                    detail = listOfNotNull(product.rule, product.notes).joinToString("\n").ifEmpty { null },
                    upcoming = sheet.upcomingFor(product.id)?.let { next ->
                        getString(R.string.fares_upcoming, Display.date(this, sheet.upcoming!!.validFrom), price(next))
                    },
                    thisStop = product.id in highlighted,
                    first = index == 0,
                    last = index == products.lastIndex,
                )
            }
        }
        if (sheet.sources.isNotEmpty()) {
            rows += FaresAdapter.Row.Title(getString(R.string.fares_sources))
            sheet.sources.forEach { source ->
                val host = Uri.parse(source.url).host?.removePrefix("www.") ?: source.url
                rows += FaresAdapter.Row.Source(source.name, host, source.url)
            }
        }
        return rows
    }

    /** Since when, when checked, an approved change, a new gazette and where the names come from. */
    private fun intro(sheet: FareSheet): String {
        val dates = listOfNotNull(
            getString(R.string.fares_valid_from, Display.date(this, sheet.validFrom)),
            sheet.reviewedAt?.let { getString(R.string.fares_reviewed, Display.date(this, it)) },
        ).joinToString(" ")
        val parts = mutableListOf(dates)
        sheet.upcoming?.takeIf { it.products.isNotEmpty() }?.let { next ->
            parts += getString(
                R.string.fares_upcoming_intro,
                Display.date(this, next.validFrom),
                next.products.joinToString(", ") { "${it.name} ${price(it)}" },
            )
        }
        if (sheet.unknownResolution) parts += getString(R.string.fares_unknown_resolution)
        parts += getString(R.string.fares_names_note)
        return parts.joinToString("\n\n")
    }

    private fun price(product: FareProduct): String =
        if (product.kind == FareKind.FREE && product.priceCents == 0) {
            getString(R.string.fare_free)
        } else {
            Display.priceRange(this, product.priceCents, product.priceMaxCents)
        }

    private fun groupTitle(group: FareGroup): String = getString(
        when (group) {
            FareGroup.SINGLE_EMT -> R.string.fares_single_emt
            FareGroup.SINGLE_RAIL -> R.string.fares_single_rail
            FareGroup.SINGLE_BUS -> R.string.fares_single_bus
            FareGroup.SINGLE_CERCANIAS -> R.string.fares_single_cercanias
            FareGroup.SINGLE_OTHER -> R.string.fares_single_other
            FareGroup.TEN_TRIPS -> R.string.fares_ten_trips
            FareGroup.PASS_30 -> R.string.fares_pass30
            FareGroup.YOUNG_AND_FREE -> R.string.fares_young_free
            FareGroup.TOURIST -> R.string.fares_tourist
            FareGroup.SUPPLEMENT -> R.string.fares_supplement
            FareGroup.OTHER -> R.string.fares_other
        },
    )

    /** Official page or gazette in the browser: the user's own visit, not the app's traffic. */
    private fun openSource(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Snackbar.make(binding.root, url, Snackbar.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val EXTRA_NETWORK = "network"
        private const val EXTRA_PRODUCTS = "products"

        /** From a stop: its network's singles first, [productIds] marked as "this stop". */
        fun intent(context: Context, network: Network? = null, productIds: List<String> = emptyList()): Intent =
            Intent(context, FaresActivity::class.java)
                .putExtra(EXTRA_NETWORK, network?.takeIf { it != Network.UNKNOWN }?.name)
                .putExtra(EXTRA_PRODUCTS, productIds.toTypedArray())
    }
}
