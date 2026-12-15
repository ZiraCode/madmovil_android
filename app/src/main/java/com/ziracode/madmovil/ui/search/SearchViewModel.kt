package com.ziracode.madmovil.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziracode.madmovil.data.SearchRepository
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.domain.SearchResults
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val results: SearchResults? = null,
    val loading: Boolean = false,
    val problem: ApiResult.Failure? = null,
)

/** One /search call per pause in typing (300 ms, like the web); older calls are cancelled. */
@OptIn(FlowPreview::class)
class SearchViewModel(private val repository: SearchRepository) : ViewModel() {

    private val query = MutableStateFlow("")
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            query.map { it.trim() }
                .distinctUntilChanged()
                .debounce { if (it.isEmpty()) 0L else DEBOUNCE_MS }
                .collectLatest { q ->
                    if (q.isEmpty()) {
                        _state.value = SearchUiState()
                        return@collectLatest
                    }
                    _state.value = _state.value.copy(query = q, loading = true, problem = null)
                    _state.value = when (val result = repository.search(q)) {
                        is ApiResult.Success -> SearchUiState(q, result.data, loading = false)
                        is ApiResult.Failure -> _state.value.copy(loading = false, problem = result)
                    }
                }
        }
    }

    fun onQuery(text: String) {
        query.value = text
    }

    fun retry() {
        val q = query.value
        query.value = ""
        query.value = q
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
    }
}
