package com.opentube.tv.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.opentube.tv.data.extractor.SearchSuggestionsRepository
import com.opentube.tv.data.extractor.StreamError
import com.opentube.tv.data.extractor.StreamRepository
import com.opentube.tv.data.extractor.StreamResult
import com.opentube.tv.data.history.UserAffinityStore
import com.opentube.tv.data.model.SearchFilter
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.ranking.RecommendationEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val activeFilter: SearchFilter = SearchFilter.ALL,
    val suggestions: List<String> = emptyList(),
    val isLoadingSuggestions: Boolean = false,
    val rawResults: List<VideoItem> = emptyList(),
    val results: List<VideoItem> = emptyList(),
    val isSearching: Boolean = false,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val errorMessage: String? = null,
    val isRateLimitedError: Boolean = false
)

class SearchViewModel(
    private val streamRepository: StreamRepository,
    private val suggestionsRepository: SearchSuggestionsRepository,
    private val userAffinityStore: UserAffinityStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SearchUiState(
            suggestions = RecommendationEngine.buildPersonalizedSearchSuggestions(
                userAffinityStore.snapshot.value
            )
        )
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var nextPageToken: String? = null

    fun onQueryChanged(newQuery: String) {
        _uiState.update { it.copy(query = newQuery) }
        suggestionJob?.cancel()

        val trimmed = newQuery.trim()
        if (trimmed.length < 2) {
            _uiState.update {
                it.copy(
                    suggestions = RecommendationEngine.buildPersonalizedSearchSuggestions(
                        userAffinityStore.snapshot.value
                    ),
                    isLoadingSuggestions = false
                )
            }
            return
        }

        suggestionJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSuggestions = true) }
            delay(200L)
            val remote = suggestionsRepository.getSuggestions(trimmed, limit = 8)
            val localMatches = userAffinityStore.getRecentSearches()
                .filter { it.contains(trimmed, ignoreCase = true) && !it.equals(trimmed, ignoreCase = true) }
                .take(3)
            val combined = (localMatches + remote)
                .distinctBy { it.lowercase() }
                .take(9)
            _uiState.update {
                it.copy(
                    suggestions = if (combined.isEmpty()) listOf(trimmed) else combined,
                    isLoadingSuggestions = false
                )
            }
        }
    }

    fun selectFilter(filter: SearchFilter) {
        if (filter == _uiState.value.activeFilter) return
        _uiState.update { state ->
            state.copy(
                activeFilter = filter,
                results = rankAndFilter(state.submittedQuery, state.rawResults, filter)
            )
        }
        val state = _uiState.value
        if (filter == SearchFilter.SHORTS && state.submittedQuery.isNotBlank() && state.results.size < 4) {
            fetchDedicatedShortsForSearch(state.submittedQuery)
        }
    }

    private fun fetchDedicatedShortsForSearch(query: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            when (val res = streamRepository.getShortsForSeed(query, pageToken = null)) {
                is StreamResult.Success -> {
                    _uiState.update { current ->
                        if (current.submittedQuery != query) return@update current
                        val existingIds = current.rawResults.map { it.id }.toHashSet()
                        val merged = current.rawResults + res.data.items.filter { existingIds.add(it.id) }
                        current.copy(
                            rawResults = merged,
                            results = rankAndFilter(current.submittedQuery, merged, current.activeFilter),
                            isLoadingMore = false
                        )
                    }
                }
                is StreamResult.Error -> {
                    _uiState.update { it.copy(isLoadingMore = false) }
                }
            }
        }
    }

    fun submitSearch(queryOverride: String? = null) {
        val searchTerm = (queryOverride ?: _uiState.value.query).trim()
        if (searchTerm.isEmpty()) return

        userAffinityStore.recordSearch(searchTerm)
        nextPageToken = null
        loadMoreJob?.cancel()
        searchJob?.cancel()

        _uiState.update {
            it.copy(
                query = searchTerm,
                submittedQuery = searchTerm,
                isSearching = true,
                isLoadingMore = false,
                canLoadMore = false,
                errorMessage = null,
                isRateLimitedError = false
            )
        }

        searchJob = viewModelScope.launch {
            when (val result = streamRepository.searchPaged(searchTerm, pageToken = null)) {
                is StreamResult.Success -> {
                    nextPageToken = result.data.nextPageToken
                    val raw = result.data.items.distinctBy { it.id }
                    _uiState.update { state ->
                        state.copy(
                            rawResults = raw,
                            results = rankAndFilter(searchTerm, raw, state.activeFilter),
                            isSearching = false,
                            canLoadMore = !nextPageToken.isNullOrBlank(),
                            errorMessage = if (raw.isEmpty()) "No videos matched \"$searchTerm\"." else null
                        )
                    }
                }
                is StreamResult.Error -> {
                    _uiState.update {
                        it.copy(
                            rawResults = emptyList(),
                            results = emptyList(),
                            isSearching = false,
                            canLoadMore = false,
                            errorMessage = result.error.message,
                            isRateLimitedError = result.error is StreamError.Http403RateLimited
                        )
                    }
                }
            }
        }
    }

    fun loadMore() {
        val state = _uiState.value
        val token = nextPageToken
        if (state.submittedQuery.isBlank() || state.isSearching || state.isLoadingMore || token.isNullOrBlank()) {
            return
        }

        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            when (val result = streamRepository.searchPaged(state.submittedQuery, pageToken = token)) {
                is StreamResult.Success -> {
                    nextPageToken = result.data.nextPageToken
                    _uiState.update { current ->
                        val existingIds = current.rawResults.map { it.id }.toHashSet()
                        val merged = current.rawResults + result.data.items.filter { existingIds.add(it.id) }
                        current.copy(
                            rawResults = merged,
                            results = rankAndFilter(current.submittedQuery, merged, current.activeFilter),
                            isLoadingMore = false,
                            canLoadMore = !nextPageToken.isNullOrBlank()
                        )
                    }
                }
                is StreamResult.Error -> {
                    _uiState.update { it.copy(isLoadingMore = false, canLoadMore = false) }
                }
            }
        }
    }

    fun clearQuery() {
        suggestionJob?.cancel()
        _uiState.update {
            it.copy(
                query = "",
                suggestions = RecommendationEngine.buildPersonalizedSearchSuggestions(
                    userAffinityStore.snapshot.value
                ),
                isLoadingSuggestions = false
            )
        }
    }

    fun retry() {
        val submitted = _uiState.value.submittedQuery.ifBlank { _uiState.value.query }
        if (submitted.isNotBlank()) submitSearch(submitted)
    }

    fun currentShortsResults(): List<VideoItem> {
        return _uiState.value.rawResults.filter { RecommendationEngine.isShortCandidate(it) }
    }

    private fun rankAndFilter(
        query: String,
        raw: List<VideoItem>,
        filter: SearchFilter
    ): List<VideoItem> {
        val snapshot = userAffinityStore.snapshot.value
        val filtered = when (filter) {
            SearchFilter.ALL -> raw
            SearchFilter.VIDEOS -> raw.filterNot { RecommendationEngine.isShortCandidate(it) }
            SearchFilter.SHORTS -> raw.filter { RecommendationEngine.isShortCandidate(it) }
        }
        return RecommendationEngine.rankSearchResults(
            query = query,
            candidates = filtered,
            snapshot = snapshot
        )
    }

    class Factory(
        private val streamRepository: StreamRepository,
        private val suggestionsRepository: SearchSuggestionsRepository,
        private val userAffinityStore: UserAffinityStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SearchViewModel(streamRepository, suggestionsRepository, userAffinityStore) as T
        }
    }
}
