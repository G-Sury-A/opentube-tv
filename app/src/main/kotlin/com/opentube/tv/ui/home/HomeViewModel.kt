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
import com.opentube.tv.data.history.UserAffinityStore
import com.opentube.tv.data.history.WatchHistoryStore
import com.opentube.tv.data.model.ForYouSection
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.ranking.RecommendationEngine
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
    val activeSectionTitle: String = "Recommended For You",
    val videos: List<VideoItem> = emptyList(),
    val shortsPool: List<VideoItem> = emptyList(),
    val forYouSections: List<ForYouSection> = emptyList(),
    val progressByVideoId: Map<String, Float> = emptyMap(),
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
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
    private val watchHistoryStore: WatchHistoryStore,
    private val userAffinityStore: UserAffinityStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val authState: StateFlow<AuthState> = authRepository.authState

    private var fetchJob: Job? = null
    private var loadMoreJob: Job? = null

    // Endless pagination cursors
    private var currentTabPageToken: String? = null
    private var forYouVideoSeeds: List<String> = emptyList()
    private var forYouVideoSeedCursor = 0
    private var forYouShortsSeeds: List<String> = emptyList()
    private var forYouShortsSeedCursor = 0
    private var forYouTrendingToken: String? = null
    private val videoSeedPageTokens = mutableMapOf<String, String>()
    private val shortsSeedPageTokens = mutableMapOf<String, String>()
    private val seenVideoIds = LinkedHashSet<String>()
    private val seenShortIds = LinkedHashSet<String>()

    init {
        userAffinityStore.seedFromWatchHistoryIfEmpty(watchHistoryStore.history.value)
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
                            isLoadingMore = false,
                            canLoadMore = false,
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

    fun selectTab(tab: HomeTab, focusGridWhenDone: Boolean = false) {
        loadMoreJob?.cancel()
        currentTabPageToken = null
        when (tab) {
            HomeTab.RECOMMENDED -> loadInitialForYou(focusGridWhenDone)

            HomeTab.TRENDING -> loadPagedTab(
                tab = HomeTab.TRENDING,
                sectionTitle = "Trending on YouTube",
                focusGridWhenDone = focusGridWhenDone
            ) { token -> streamRepository.getTrendingPaged(token) }

            HomeTab.MUSIC -> loadPagedTab(
                tab = HomeTab.MUSIC,
                sectionTitle = "Music",
                focusGridWhenDone = focusGridWhenDone
            ) { token -> streamRepository.searchPaged("music videos official trending", token) }

            HomeTab.GAMING -> loadPagedTab(
                tab = HomeTab.GAMING,
                sectionTitle = "Gaming",
                focusGridWhenDone = focusGridWhenDone
            ) { token -> streamRepository.searchPaged("gaming live gameplay highlights", token) }

            HomeTab.SUBSCRIPTIONS -> {
                if (!authRepository.isSignedIn) {
                    showSignInRequired(HomeTab.SUBSCRIPTIONS, "Subscriptions")
                } else {
                    loadSimpleFeed(
                        tab = HomeTab.SUBSCRIPTIONS,
                        sectionTitle = "Subscriptions",
                        focusGridWhenDone = focusGridWhenDone
                    ) {
                        val res = accountRepository.getSubscriptionVideos()
                        if (res is StreamResult.Success) {
                            userAffinityStore.updateSubscribedChannels(
                                accountRepository.getCachedSubscribedChannelNames()
                            )
                        }
                        res
                    }
                }
            }

            HomeTab.LIKED -> {
                if (!authRepository.isSignedIn) {
                    showSignInRequired(HomeTab.LIKED, "Liked Videos")
                } else {
                    loadSimpleFeed(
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
                        isLoadingMore = false,
                        canLoadMore = false,
                        errorMessage = if (entries.isEmpty()) "No watch history yet. Play any video to resume later!" else null,
                        isRateLimitedError = false,
                        requiresSignIn = false,
                        lastFocusedIndex = 0
                    )
                }
            }

            HomeTab.SEARCH -> Unit // Dedicated SearchScreen handles Search.
        }
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore || !state.canLoadMore) return

        when (state.activeTab) {
            HomeTab.RECOMMENDED -> loadMoreForYou()
            HomeTab.TRENDING -> appendPagedTab { streamRepository.getTrendingPaged(currentTabPageToken) }
            HomeTab.MUSIC -> appendPagedTab { streamRepository.searchPaged("music videos official trending", currentTabPageToken) }
            HomeTab.GAMING -> appendPagedTab { streamRepository.searchPaged("gaming live gameplay highlights", currentTabPageToken) }
            else -> Unit
        }
    }

    fun requestFocusContent() {
        _uiState.update { it.copy(focusGridRequestToken = it.focusGridRequestToken + 1) }
    }

    /**
     * Used by the scrollable vertical Shorts player when the user scrolls near the end of the queue.
     */
    suspend fun fetchMoreShortsBatch(): List<VideoItem> {
        val snapshot = userAffinityStore.snapshot.value
        val watchedIds = watchHistoryStore.history.value.map { it.id }.toSet() + snapshot.viewedShortIds
        if (forYouShortsSeeds.isEmpty()) {
            forYouShortsSeeds = RecommendationEngine.buildShortsSeeds(snapshot)
        }
        val collected = fetchShortsFromNextSeeds(maxSeeds = 2)
        if (collected.isEmpty()) return emptyList()
        val ranked = RecommendationEngine.rankAndInterleaveShorts(
            candidates = collected,
            snapshot = snapshot,
            watchedIds = watchedIds
        )
        _uiState.update { current ->
            val mergedShorts = (current.shortsPool + ranked).distinctBy { it.id }
            current.copy(
                shortsPool = mergedShorts,
                forYouSections = if (current.activeTab == HomeTab.RECOMMENDED) {
                    RecommendationEngine.buildForYouSections(current.videos, mergedShorts)
                } else {
                    current.forYouSections
                }
            )
        }
        return ranked
    }

    fun retry() {
        selectTab(_uiState.value.activeTab, focusGridWhenDone = false)
    }

    fun rememberFocusedIndex(index: Int) {
        if (index >= 0) {
            _uiState.update { it.copy(lastFocusedIndex = index) }
        }
    }

    private fun showSignInRequired(tab: HomeTab, title: String) {
        fetchJob?.cancel()
        _uiState.update {
            it.copy(
                activeTab = tab,
                activeSectionTitle = title,
                videos = emptyList(),
                forYouSections = emptyList(),
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = false,
                errorMessage = null,
                isRateLimitedError = false,
                requiresSignIn = true
            )
        }
    }

    private fun loadInitialForYou(focusGridWhenDone: Boolean) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeTab = HomeTab.RECOMMENDED,
                    activeSectionTitle = "Recommended For You",
                    isLoading = true,
                    isLoadingMore = false,
                    canLoadMore = true,
                    errorMessage = null,
                    isRateLimitedError = false,
                    requiresSignIn = false,
                    lastFocusedIndex = 0
                )
            }

            // Reset endless pagination state cleanly.
            seenVideoIds.clear()
            seenShortIds.clear()
            videoSeedPageTokens.clear()
            shortsSeedPageTokens.clear()
            forYouVideoSeedCursor = 0
            forYouShortsSeedCursor = 0
            forYouTrendingToken = null

            val watchedIds = watchHistoryStore.history.value.map { it.id }.toSet()
            val viewedShortIds = userAffinityStore.snapshot.value.viewedShortIds
            val excludedShortIds = watchedIds + viewedShortIds
            val rawVideos = mutableListOf<VideoItem>()
            val rawShorts = mutableListOf<VideoItem>()
            var lastError: StreamError? = null

            // 1. Mix in signed-in subscriptions and sync channel names for affinity ranking.
            if (authRepository.isSignedIn) {
                when (val subs = accountRepository.getSubscriptionVideos()) {
                    is StreamResult.Success -> {
                        userAffinityStore.updateSubscribedChannels(
                            accountRepository.getCachedSubscribedChannelNames()
                        )
                        subs.data.forEach { item ->
                            if (RecommendationEngine.isShortCandidate(item)) {
                                rawShorts.add(item.copy(isShort = true))
                            } else {
                                rawVideos.add(item)
                            }
                        }
                    }
                    is StreamResult.Error -> Unit
                }
            }

            val snapshot = userAffinityStore.snapshot.value
            forYouVideoSeeds = RecommendationEngine.buildTopicSeeds(snapshot)
            forYouShortsSeeds = RecommendationEngine.buildShortsSeeds(snapshot)

            // 2. Fetch opening videos from top personalized seeds (2 seeds).
            for (seed in forYouVideoSeeds.take(2)) {
                forYouVideoSeedCursor++
                when (val res = streamRepository.searchPaged(seed, pageToken = null)) {
                    is StreamResult.Success -> {
                        res.data.nextPageToken?.let { videoSeedPageTokens[seed] = it }
                        res.data.items.forEach { item ->
                            if (RecommendationEngine.isShortCandidate(item)) {
                                rawShorts.add(item.copy(isShort = true))
                            } else {
                                rawVideos.add(item)
                            }
                        }
                    }
                    is StreamResult.Error -> lastError = res.error
                }
            }

            // 3. Always blend in Trending page 1 so cold-start & sparse histories feel rich and current.
            when (val trending = streamRepository.getTrendingPaged(pageToken = null)) {
                is StreamResult.Success -> {
                    forYouTrendingToken = trending.data.nextPageToken
                    trending.data.items.forEach { item ->
                        if (RecommendationEngine.isShortCandidate(item)) {
                            rawShorts.add(item.copy(isShort = true))
                        } else {
                            rawVideos.add(item)
                        }
                    }
                }
                is StreamResult.Error -> if (lastError == null) lastError = trending.error
            }

            // 4. Fetch opening Shorts shelf from multiple distinct subscribed/watched + legacy English channels.
            rawShorts.addAll(fetchShortsFromNextSeeds(maxSeeds = 6))

            val rankedVideos = RecommendationEngine.rankVideos(
                candidates = rawVideos.filter { seenVideoIds.add(it.id) },
                snapshot = snapshot,
                watchedIds = watchedIds
            )
            val rankedShorts = RecommendationEngine.rankAndInterleaveShorts(
                candidates = rawShorts.filter { it.id !in excludedShortIds && seenShortIds.add(it.id) },
                snapshot = snapshot,
                watchedIds = excludedShortIds,
                excludeWatched = true
            )
            val sections = RecommendationEngine.buildForYouSections(rankedVideos, rankedShorts)

            if (rankedVideos.isEmpty() && lastError != null) {
                _uiState.update {
                    it.copy(
                        videos = emptyList(),
                        shortsPool = emptyList(),
                        forYouSections = emptyList(),
                        isLoading = false,
                        canLoadMore = false,
                        errorMessage = lastError.message,
                        isRateLimitedError = lastError is StreamError.Http403RateLimited
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        videos = rankedVideos,
                        shortsPool = rankedShorts,
                        forYouSections = sections,
                        isLoading = false,
                        canLoadMore = true,
                        errorMessage = if (rankedVideos.isEmpty()) "No videos available here yet." else null,
                        isRateLimitedError = false,
                        focusGridRequestToken = if (focusGridWhenDone && sections.isNotEmpty()) {
                            it.focusGridRequestToken + 1
                        } else {
                            it.focusGridRequestToken
                        }
                    )
                }
            }
        }
    }

    private fun loadMoreForYou() {
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }

            val snapshot = userAffinityStore.snapshot.value
            val watchedIds = watchHistoryStore.history.value.map { it.id }.toSet()
            val viewedShortIds = userAffinityStore.snapshot.value.viewedShortIds
            val excludedShortIds = watchedIds + viewedShortIds
            val newVideosRaw = mutableListOf<VideoItem>()
            val newShortsRaw = mutableListOf<VideoItem>()

            // 1. Pull next page of Trending if available.
            val trendingToken = forYouTrendingToken
            if (!trendingToken.isNullOrBlank()) {
                when (val res = streamRepository.getTrendingPaged(trendingToken)) {
                    is StreamResult.Success -> {
                        forYouTrendingToken = res.data.nextPageToken
                        res.data.items.forEach { item ->
                            if (RecommendationEngine.isShortCandidate(item)) {
                                newShortsRaw.add(item.copy(isShort = true))
                            } else {
                                newVideosRaw.add(item)
                            }
                        }
                    }
                    is StreamResult.Error -> forYouTrendingToken = null
                }
            }

            // 2. Pull next page token or next rotating video seed so feed stays endless.
            val nextVideoBatch = fetchVideosFromNextSeed()
            nextVideoBatch.forEach { item ->
                if (RecommendationEngine.isShortCandidate(item)) {
                    newShortsRaw.add(item.copy(isShort = true))
                } else {
                    newVideosRaw.add(item)
                }
            }

            // 3. Pull another batch of true Shorts to keep inserting Shorts shelves after every 2 rows!
            newShortsRaw.addAll(fetchShortsFromNextSeeds(maxSeeds = 2))

            val uniqueNewVideos = RecommendationEngine.rankVideos(
                candidates = newVideosRaw.filter { seenVideoIds.add(it.id) },
                snapshot = snapshot,
                watchedIds = watchedIds
            )
            val uniqueNewShorts = RecommendationEngine.rankAndInterleaveShorts(
                candidates = newShortsRaw.filter { it.id !in excludedShortIds && seenShortIds.add(it.id) },
                snapshot = snapshot,
                watchedIds = excludedShortIds,
                excludeWatched = true
            )

            _uiState.update { current ->
                val mergedVideos = current.videos + uniqueNewVideos
                val mergedShorts = current.shortsPool + uniqueNewShorts
                val hasMoreSeeds = forYouVideoSeeds.isNotEmpty() || forYouShortsSeeds.isNotEmpty()
                current.copy(
                    videos = mergedVideos,
                    shortsPool = mergedShorts,
                    forYouSections = RecommendationEngine.buildForYouSections(mergedVideos, mergedShorts),
                    isLoadingMore = false,
                    // Stay endless as long as we got new items or still have rotating seeds to cycle through.
                    canLoadMore = uniqueNewVideos.isNotEmpty() || uniqueNewShorts.isNotEmpty() || hasMoreSeeds
                )
            }
        }
    }

    private suspend fun fetchVideosFromNextSeed(): List<VideoItem> {
        if (forYouVideoSeeds.isEmpty()) return emptyList()
        // First try continuing an existing seed page token for deeper results.
        val tokenEntry = videoSeedPageTokens.entries.firstOrNull()
        if (tokenEntry != null) {
            val seed = tokenEntry.key
            val token = videoSeedPageTokens.remove(seed)
            when (val res = streamRepository.searchPaged(seed, token)) {
                is StreamResult.Success -> {
                    res.data.nextPageToken?.let { videoSeedPageTokens[seed] = it }
                    if (res.data.items.isNotEmpty()) return res.data.items
                }
                is StreamResult.Error -> Unit
            }
        }

        // Otherwise move to the next seed (wrap around with broader modifier if cycled).
        val seedIndex = forYouVideoSeedCursor % forYouVideoSeeds.size
        val cycle = forYouVideoSeedCursor / forYouVideoSeeds.size
        forYouVideoSeedCursor++
        val baseSeed = forYouVideoSeeds[seedIndex]
        val query = when (cycle) {
            0 -> baseSeed
            1 -> "$baseSeed documentary explained"
            else -> "$baseSeed latest"
        }
        return when (val res = streamRepository.searchPaged(query, pageToken = null)) {
            is StreamResult.Success -> {
                res.data.nextPageToken?.let { videoSeedPageTokens[query] = it }
                res.data.items
            }
            is StreamResult.Error -> emptyList()
        }
    }

    private suspend fun fetchShortsFromNextSeeds(maxSeeds: Int): List<VideoItem> {
        if (forYouShortsSeeds.isEmpty()) return emptyList()
        val collected = mutableListOf<VideoItem>()
        repeat(maxSeeds) {
            val seedIndex = forYouShortsSeedCursor % forYouShortsSeeds.size
            val cycle = forYouShortsSeedCursor / forYouShortsSeeds.size
            forYouShortsSeedCursor++
            val seed = forYouShortsSeeds[seedIndex]
            val pageToken = if (cycle > 0) shortsSeedPageTokens.remove(seed) else null
            when (val res = streamRepository.getShortsForSeed(seed, pageToken = pageToken)) {
                is StreamResult.Success -> {
                    res.data.nextPageToken?.let { tok -> shortsSeedPageTokens[seed] = tok }
                    collected.addAll(res.data.items.take(12))
                }
                is StreamResult.Error -> Unit
            }
        }
        return collected
    }

    private fun loadPagedTab(
        tab: HomeTab,
        sectionTitle: String,
        focusGridWhenDone: Boolean,
        loader: suspend (String?) -> StreamResult<com.opentube.tv.data.model.PagedVideos>
    ) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeTab = tab,
                    activeSectionTitle = sectionTitle,
                    isLoading = true,
                    isLoadingMore = false,
                    canLoadMore = false,
                    errorMessage = null,
                    isRateLimitedError = false,
                    requiresSignIn = false,
                    lastFocusedIndex = 0
                )
            }
            when (val result = loader(null)) {
                is StreamResult.Success -> {
                    currentTabPageToken = result.data.nextPageToken
                    val items = result.data.items.distinctBy { it.id }
                    _uiState.update {
                        it.copy(
                            videos = items,
                            isLoading = false,
                            canLoadMore = !currentTabPageToken.isNullOrBlank(),
                            errorMessage = if (items.isEmpty()) "No videos available here yet." else null,
                            isRateLimitedError = false,
                            focusGridRequestToken = if (focusGridWhenDone && items.isNotEmpty()) {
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
                            canLoadMore = false,
                            errorMessage = result.error.message,
                            isRateLimitedError = result.error is StreamError.Http403RateLimited
                        )
                    }
                }
            }
        }
    }

    private fun appendPagedTab(
        loader: suspend () -> StreamResult<com.opentube.tv.data.model.PagedVideos>
    ) {
        if (currentTabPageToken.isNullOrBlank()) {
            _uiState.update { it.copy(canLoadMore = false) }
            return
        }
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            when (val result = loader()) {
                is StreamResult.Success -> {
                    currentTabPageToken = result.data.nextPageToken
                    _uiState.update { state ->
                        val existing = state.videos.map { it.id }.toHashSet()
                        val merged = state.videos + result.data.items.filter { existing.add(it.id) }
                        state.copy(
                            videos = merged,
                            isLoadingMore = false,
                            canLoadMore = !currentTabPageToken.isNullOrBlank()
                        )
                    }
                }
                is StreamResult.Error -> {
                    _uiState.update { it.copy(isLoadingMore = false, canLoadMore = false) }
                }
            }
        }
    }

    private fun loadSimpleFeed(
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
                    isLoadingMore = false,
                    canLoadMore = false,
                    errorMessage = null,
                    isRateLimitedError = false,
                    requiresSignIn = false,
                    lastFocusedIndex = 0
                )
            }
            when (val result = loader()) {
                is StreamResult.Success -> {
                    val items = result.data.distinctBy { it.id }
                    _uiState.update {
                        it.copy(
                            videos = items,
                            isLoading = false,
                            errorMessage = if (items.isEmpty()) "No videos available here yet." else null,
                            isRateLimitedError = false,
                            focusGridRequestToken = if (focusGridWhenDone && items.isNotEmpty()) {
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
                            isRateLimitedError = result.error is StreamError.Http403RateLimited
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
        private val watchHistoryStore: WatchHistoryStore,
        private val userAffinityStore: UserAffinityStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(
                streamRepository,
                authRepository,
                accountRepository,
                watchHistoryStore,
                userAffinityStore
            ) as T
        }
    }
}
