package com.ziracode.madmovil.ui.search

import androidx.activity.enableEdgeToEdge
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.LinearLayoutManager
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.databinding.ActivitySearchBinding
import com.ziracode.madmovil.domain.LineResult
import com.ziracode.madmovil.domain.Recent
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.common.ReadingWidth
import com.ziracode.madmovil.ui.line.LineActivity
import com.ziracode.madmovil.ui.stop.StopActivity
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Search box: stops (EMT and CRTM) and lines, grouped. */
class SearchActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySearchBinding

    private val viewModel: SearchViewModel by viewModels {
        viewModelFactory { initializer { SearchViewModel(appGraph.search) } }
    }

    private val adapter = SearchAdapter(
        onLine = ::openLine,
        onStop = { startActivity(StopActivity.intent(this, it.stop, it.name)) },
        onRecent = ::openRecent,
        onClearRecents = { appGraph.recents.clear() },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.backButton.setOnClickListener { finish() }
        binding.clearButton.setOnClickListener { binding.query.text?.clear() }
        ReadingWidth.margins(binding.searchBar, binding.results.noticeCard)
        ReadingWidth.padding(binding.results.list)
        binding.results.list.layoutManager = LinearLayoutManager(this)
        binding.results.list.adapter = adapter
        binding.results.list.itemAnimator = null
        binding.results.retryButton.setOnClickListener { viewModel.retry() }
        binding.query.doAfterTextChanged {
            binding.clearButton.visibility = if (it.isNullOrEmpty()) android.view.View.INVISIBLE else android.view.View.VISIBLE
            viewModel.onQuery(it?.toString().orEmpty())
        }
        binding.query.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else {
                false
            }
        }
        // Scrolling the results hides the keyboard so they can be read.
        binding.results.list.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: androidx.recyclerview.widget.RecyclerView, newState: Int) {
                if (newState == androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        if (savedInstanceState == null) binding.query.requestFocus()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(viewModel.state, appGraph.recents.items) { state, recents -> state to recents }
                        .collect { (state, recents) -> render(state, recents) }
                }
                launch {
                    appGraph.lines.palette.collect {
                        adapter.palette = it
                        adapter.notifyDataSetChanged()
                    }
                }
                launch { appGraph.lines.ensureLoaded() }
            }
        }
    }

    private fun render(state: SearchUiState, recents: List<Recent>) {
        val results = state.results
        binding.searchProgress.visibility = if (state.loading) android.view.View.VISIBLE else android.view.View.INVISIBLE
        val showRecents = state.query.isEmpty() && recents.isNotEmpty()
        if (showRecents) {
            adapter.submitRecents(recents)
        } else {
            adapter.submit(results, getString(R.string.search_lines), getString(R.string.search_stops))
        }

        val panel = binding.results
        val notice = when {
            results == null -> null
            results.degraded -> getString(R.string.search_degraded)
            results.totalStops > results.stops.size -> getString(R.string.search_more, results.stops.size, results.totalStops)
            else -> null
        }
        panel.noticeCard.isVisible = notice != null && !showRecents
        panel.noticeText.text = notice

        val message = when {
            state.problem != null && results == null -> Display.problemText(this, state.problem)
            showRecents -> null
            state.query.isEmpty() -> getString(R.string.search_prompt)
            results != null && results.lines.isEmpty() && results.stops.isEmpty() ->
                getString(R.string.search_no_results, state.query)
            else -> null
        }
        panel.messageBox.isVisible = message != null
        panel.messageText.text = message
        panel.retryButton.isVisible = state.problem != null && results == null && state.problem !is ApiResult.RateLimited
        panel.list.isVisible = message == null
        panel.progress.isVisible = false
    }

    private fun openLine(line: LineResult) {
        startActivity(LineActivity.intent(this, line.network, line.label, line.id, line.name))
    }

    private fun openRecent(recent: Recent) {
        val stop = recent.stop
        if (stop != null) {
            startActivity(StopActivity.intent(this, stop, recent.name))
        } else {
            startActivity(LineActivity.intent(this, recent.networkOrUnknown, recent.label.orEmpty(), recent.routeId, recent.name))
        }
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(binding.query.windowToken, 0)
    }

    companion object {
        fun intent(context: Context) = Intent(context, SearchActivity::class.java)
    }
}
