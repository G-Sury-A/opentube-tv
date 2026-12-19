package com.opentube.tv.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.opentube.tv.data.account.YouTubeAccountRepository
import com.opentube.tv.data.auth.AuthState
import com.opentube.tv.data.auth.GoogleAuthRepository
import com.opentube.tv.data.extractor.StreamError
import com.opentube.tv.data.extractor.StreamRepository
import com.opentube.tv.data.extractor.StreamResult
import com.opentube.tv.data.history.WatchHistoryStore
import com.opentube.tv.data.model.VideoItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HomeTab(val label: String) {
    TRENDING("Home"),
    RECOMMENDED("For You"),
    MUSIC("Music"),
    GAMING("Gaming"),
    SUBSCRIPTIONS("Subs"),
    LIKED("Liked"),
    HISTORY("History"),
    SEARCH("Search")
}

data class HomeUiState(
    val activeTab: HomeTab = HomeTab.RECOMMENDED,
    val query: String = "",
    val activeSectionTitle: String = "Recommended For You",
    val videos: List<VideoItem> = emptyList(),
    val progressByVideoId: Map<String, Float> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val isRateLimitedError: Boolean = false,
    val requiresSignIn: Boolean = false,
    val lastFocusedIndex: Int = 0,
    val focusGridRequestToken: Int = 0
)

class HomeViewModel(
    private val streamRepository: StreamRepository,
    private val authRepository: GoogleAuthRepository,
    private val accountRepository: YouTubeAccountRepository,
    private val watchHistoryStore: WatchHistoryStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val authState: StateFlow<AuthState> = authRepository.authState

    private var fetchJob: Job? = null

    init {
        selectTab(HomeTab.RECOMMENDED, focusGridWhenDone = true)
        viewModelScope.launch {
            watchHistoryStore.history.collect { entries ->
                val progressMap = entries.associate { it.id to it.progressFraction() }
                _uiState.update { state ->
                    if (state.activeTab == HomeTab.HISTORY) {
                        state.copy(
                            videos = entries.map { it.toVideoItem() },
                            progressByVideoId = progressMap,
                            isLoading = false,
                            errorMessage = if (entries.isEmpty()) "No watch history yet. Play any video to resume later!" else null,
                            requiresSignIn = false
                        )
                    } else {
                        state.copy(progressByVideoId = progressMap)
                    }
                }
            }
        }
    }

    fun onQueryChanged(newQuery: String) {
        _uiState.update { it.copy(query = newQuery) }
    }

    fun selectTab(tab: HomeTab, focusGridWhenDone: Boolean = false) {
        when (tab) {
            HomeTab.TRENDING -> loadFeed(
                tab = HomeTab.TRENDING,
                sectionTitle = "Trending on YouTube",
                focusGridWhenDone = focusGridWhenDone
            ) { streamRepository.getTrendingFeed() }

            HomeTab.RECOMMENDED -> loadFeed(
                tab = HomeTab.RECOMMENDED,
                sectionTitle = "Recommended For You",
                focusGridWhenDone = focusGridWhenDone
            ) { loadRecommendations() }

            HomeTab.MUSIC -> loadFeed(
                tab = HomeTab.MUSIC,
                sectionTitle = "Music",
                focusGridWhenDone = focusGridWhenDone
            ) { streamRepository.search("music videos official trending") }

            HomeTab.GAMING -> loadFeed(
                tab = HomeTab.GAMING,
                sectionTitle = "Gaming",
                focusGridWhenDone = focusGridWhenDone
            ) { streamRepository.search("gaming live gameplay highlights") }

            HomeTab.SUBSCRIPTIONS -> {
                if (!authRepository.isSignedIn) {
                    fetchJob?.cancel()
                    _uiState.update {
                        it.copy(
                            activeTab = HomeTab.SUBSCRIPTIONS,
                            activeSectionTitle = "Subscriptions",
                            videos = emptyList(),
                            isLoading = false,
                            errorMessage = null,
                            isRateLimitedError = false,
                            requiresSignIn = true
                        )
                    }
                } else {
                    loadFeed(
                        tab = HomeTab.SUBSCRIPTIONS,
                        sectionTitle = "Subscriptions",
                        focusGridWhenDone = focusGridWhenDone
                    ) { accountRepository.getSubscriptionVideos() }
                }
            }

            HomeTab.LIKED -> {
                if (!authRepository.isSignedIn) {
                    fetchJob?.cancel()
                    _uiState.update {
                        it.copy(
                            activeTab = HomeTab.LIKED,
                            activeSectionTitle = "Liked Videos",
                            videos = emptyList(),
                            isLoading = false,
                            errorMessage = null,
                            isRateLimitedError = false,
                            requiresSignIn = true
                        )
                    }
                } else {
                    loadFeed(
                        tab = HomeTab.LIKED,
                        sectionTitle = "Liked Videos",
                        focusGridWhenDone = focusGridWhenDone
                    ) { accountRepository.getLikedVideos() }
                }
            }

            HomeTab.HISTORY -> {
                fetchJob?.cancel()
                val entries = watchHistoryStore.history.value
                _uiState.update {
                    it.copy(
                        activeTab = HomeTab.HISTORY,
                        activeSectionTitle = "Watch History",
                        videos = entries.map { e -> e.toVideoItem() },
                        progressByVideoId = entries.associate { e -> e.id to e.progressFraction() },
                        isLoading = false,
                        errorMessage = if (entries.isEmpty()) "No watch history yet. Play any video to resume later!" else null,
                        isRateLimitedError = false,
                        requiresSignIn = false,
                        lastFocusedIndex = 0
                    )
                }
            }

            HomeTab.SEARCH -> submitSearch(_uiState.value.query)
        }
    }

    fun submitSearch(queryOverride: String? = null) {
        val searchTerm = (queryOverride ?: _uiState.value.query).trim()
        if (searchTerm.isEmpty()) {
            selectTab(HomeTab.TRENDING, focusGridWhenDone = true)
            return
        }
        _uiState.update { it.copy(query = searchTerm) }
        loadFeed(
            tab = HomeTab.SEARCH,
            sectionTitle = "Results for \"$searchTerm\"",
            focusGridWhenDone = true
        ) { streamRepository.search(searchTerm) }
    }

    fun loadTrending() = selectTab(HomeTab.TRENDING, focusGridWhenDone = true)

    fun retry() {
        val state = _uiState.value
        if (state.activeTab == HomeTab.SEARCH && state.query.isNotBlank()) {
            submitSearch(state.query)
        } else {
            selectTab(state.activeTab, focusGridWhenDone = false)
        }
    }

    fun rememberFocusedIndex(index: Int) {
        if (index >= 0) {
            _uiState.update { it.copy(lastFocusedIndex = index) }
        }
    }

    private suspend fun loadRecommendations(): StreamResult<List<VideoItem>> {
        val historyEntries = watchHistoryStore.history.value
        val watchedIds = historyEntries.map { it.id }.toSet()
        val merged = LinkedHashMap<String, VideoItem>()

        // 1. Mix in active account's recent subscription uploads when signed in.
        if (authRepository.isSignedIn) {
            val subs = accountRepository.getSubscriptionVideos()
            if (subs is StreamResult.Success) {
                subs.data.forEach { item ->
                    if (item.id !in watchedIds) merged.putIfAbsent(item.id, item)
                }
            }
        }

        // 2. Seed recommendations from up to 2 recent watched channels/topics.
        val seeds = historyEntries
            .map { it.channelName.ifBlank { it.title.split(" ").take(3).joinToString(" ") } }
            .filter { it.isNotBlank() }
            .distinct()
            .take(2)

        for (seed in seeds) {
            when (val res = streamRepository.search(seed)) {
                is StreamResult.Success -> {
                    res.data.forEach { item ->
                        if (item.id !in watchedIds) merged.putIfAbsent(item.id, item)
                    }
                }
                is StreamResult.Error -> Unit
            }
        }

        // 3. Fallback to Trending if user has no history and isn't signed in yet.
        if (merged.isEmpty()) {
            return streamRepository.getTrendingFeed()
        }

        return StreamResult.Success(merged.values.take(30))
    }

    private fun loadFeed(
        tab: HomeTab,
        sectionTitle: String,
        focusGridWhenDone: Boolean,
        loader: suspend () -> StreamResult<List<VideoItem>>
    ) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeTab = tab,
                    activeSectionTitle = sectionTitle,
                    isLoading = true,
                    errorMessage = null,
                    isRateLimitedError = false,
                    requiresSignIn = false,
                    lastFocusedIndex = 0
                )
            }
            when (val result = loader()) {
                is StreamResult.Success -> {
                    _uiState.update {
                        it.copy(
                            videos = result.data,
                            isLoading = false,
                            errorMessage = if (result.data.isEmpty()) "No videos available here yet." else null,
                            isRateLimitedError = false,
                            requiresSignIn = false,
                            focusGridRequestToken = if (focusGridWhenDone && result.data.isNotEmpty()) {
                                it.focusGridRequestToken + 1
                            } else {
                                it.focusGridRequestToken
                            }
                        )
                    }
                }
                is StreamResult.Error -> {
                    _uiState.update {
                        it.copy(
                            videos = emptyList(),
                            isLoading = false,
                            errorMessage = result.error.message,
                            isRateLimitedError = result.error is StreamError.Http403RateLimited,
                            requiresSignIn = false
                        )
                    }
                }
            }
        }
    }

    class Factory(
        private val streamRepository: StreamRepository,
        private val authRepository: GoogleAuthRepository,
        private val accountRepository: YouTubeAccountRepository,
        private val watchHistoryStore: WatchHistoryStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(
                streamRepository,
                authRepository,
                accountRepository,
                watchHistoryStore
            ) as T
        }
    }
}
