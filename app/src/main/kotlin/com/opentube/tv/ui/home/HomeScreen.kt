package com.opentube.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.opentube.tv.OpenTubeApp
import com.opentube.tv.data.model.ForYouSection
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.ui.home.components.ErrorBanner
import com.opentube.tv.ui.home.components.ShortsCard
import com.opentube.tv.ui.home.components.TvSideNavRail
import com.opentube.tv.ui.home.components.VideoCard
import com.opentube.tv.ui.home.components.VideoGridSkeleton
import com.opentube.tv.ui.home.components.toRailDestination
import com.opentube.tv.ui.theme.TvBackground
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSecondaryText
import com.opentube.tv.ui.theme.TvSponsorAccent
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onVideoClick: (VideoItem) -> Unit,
    onShortsClick: (List<VideoItem>, String) -> Unit,
    onSearchClick: () -> Unit,
    onAccountClick: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as OpenTubeApp
    val availableUpdate by app.appUpdateChecker.availableUpdate.collectAsStateWithLifecycle()
    val isDownloadingUpdate by app.appUpdateChecker.isDownloading.collectAsStateWithLifecycle()
    val updateError by app.appUpdateChecker.updateError.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val previewManager = remember(app) {
        VideoPreviewManager(
            appContext = app,
            streamRepository = app.streamRepository,
            scope = scope
        )
    }
    val previewState by previewManager.state.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner, previewManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                previewManager.stop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            previewManager.release()
        }
    }

    val gridState = rememberLazyGridState()
    val forYouListState = rememberLazyListState()

    val railFocusRequester = remember { FocusRequester() }
    val firstContentFocusRequester = remember { FocusRequester() }
    val retryFocusRequester = remember { FocusRequester() }

    fun tryMoveFocusToContent(): Boolean {
        return runCatching {
            firstContentFocusRequester.requestFocus()
            true
        }.getOrDefault(false)
    }

    // Automatically move focus into For You (or active feed) once loading finishes or tab requests it.
    LaunchedEffect(uiState.focusGridRequestToken, uiState.isLoading, uiState.activeTab) {
        if (uiState.isLoading) return@LaunchedEffect
        val hasContent = uiState.videos.isNotEmpty() || uiState.forYouSections.isNotEmpty()
        if (hasContent && (uiState.focusGridRequestToken > 0 || uiState.activeTab == HomeTab.RECOMMENDED)) {
            withFrameNanos { }
            if (uiState.activeTab == HomeTab.RECOMMENDED && forYouListState.firstVisibleItemIndex > 0) {
                // Only auto-jump to card #0 if user is still at the top; otherwise leave scroll position intact.
                if (uiState.focusGridRequestToken > 0) {
                    runCatching { firstContentFocusRequester.requestFocus() }
                }
            } else {
                runCatching { firstContentFocusRequester.requestFocus() }
            }
        }
    }

    // Endless pagination for For You (video rows + Shorts shelves).
    LaunchedEffect(forYouListState, uiState.activeTab, uiState.canLoadMore, uiState.isLoadingMore) {
        if (uiState.activeTab != HomeTab.RECOMMENDED) return@LaunchedEffect
        snapshotFlow {
            val layout = forYouListState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = layout.totalItemsCount
            total > 0 && lastVisible >= total - 2
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && uiState.canLoadMore && !uiState.isLoadingMore) {
                viewModel.loadMore()
            }
        }
    }

    // Endless pagination for Home / Music / Gaming grids.
    LaunchedEffect(gridState, uiState.activeTab, uiState.canLoadMore, uiState.isLoadingMore) {
        if (uiState.activeTab == HomeTab.RECOMMENDED) return@LaunchedEffect
        snapshotFlow {
            val layout = gridState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = layout.totalItemsCount
            total > 0 && lastVisible >= total - 4
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && uiState.canLoadMore && !uiState.isLoadingMore) {
                viewModel.loadMore()
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(TvBackground)
    ) {
        TvSideNavRail(
            activeDestination = uiState.activeTab.toRailDestination(),
            authState = authState,
            onSelectTab = { tab ->
                previewManager.stop()
                if (tab == uiState.activeTab && !uiState.isLoading &&
                    (uiState.videos.isNotEmpty() || uiState.forYouSections.isNotEmpty())
                ) {
                    if (!tryMoveFocusToContent()) {
                        viewModel.requestFocusContent()
                    }
                } else {
                    viewModel.selectTab(tab, focusGridWhenDone = true)
                }
            },
            onSearchClick = {
                previewManager.stop()
                onSearchClick()
            },
            onShortsClick = {
                previewManager.stop()
                val pool = uiState.shortsPool
                if (pool.isNotEmpty()) {
                    onShortsClick(pool, pool.first().id)
                } else {
                    scope.launch {
                        val fetched = viewModel.fetchMoreShortsBatch()
                        if (fetched.isNotEmpty()) {
                            onShortsClick(fetched, fetched.first().id)
                        }
                    }
                }
            },
            onAccountClick = {
                previewManager.stop()
                onAccountClick()
            },
            onRefreshClick = {
                previewManager.stop()
                viewModel.retry()
            },
            onMoveRightToContent = {
                previewManager.stop()
                when {
                    uiState.errorMessage != null && uiState.videos.isEmpty() && uiState.forYouSections.isEmpty() -> {
                        runCatching { retryFocusRequester.requestFocus(); true }.getOrDefault(false)
                    }
                    uiState.requiresSignIn -> tryMoveFocusToContent()
                    uiState.activeTab == HomeTab.RECOMMENDED && forYouListState.firstVisibleItemIndex == 0 -> {
                        tryMoveFocusToContent()
                    }
                    uiState.activeTab != HomeTab.RECOMMENDED && gridState.firstVisibleItemIndex == 0 -> {
                        tryMoveFocusToContent()
                    }
                    // When scrolled down, return false so Compose focuses the visible row right next to the rail!
                    else -> false
                }
            },
            onRailFocusChanged = { hasFocus ->
                if (hasFocus) previewManager.stop()
            },
            activeItemFocusRequester = railFocusRequester
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(top = 14.dp)
        ) {
            if (availableUpdate != null) {
                val update = availableUpdate!!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(TvSurfaceElevated)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Update available: OpenTube TV v${update.versionName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = TvSponsorAccent
                        )
                        if (!updateError.isNullOrBlank()) {
                            Text(
                                text = updateError!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TvSecondaryText
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = {
                            if (!isDownloadingUpdate) {
                                scope.launch { app.appUpdateChecker.downloadAndInstall(update) }
                            }
                        },
                        enabled = !isDownloadingUpdate,
                        colors = ButtonDefaults.colors(
                            containerColor = TvPrimaryRed,
                            contentColor = Color.White,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Text(
                            text = if (isDownloadingUpdate) "Downloading..." else "Install Update",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }

            // Section Title Header
            Text(
                text = uiState.activeSectionTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = TvPrimaryWhite,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 6.dp)
            )

            if (uiState.requiresSignIn) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 24.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(TvSurface)
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = null,
                        tint = TvSecondaryText,
                        modifier = Modifier.size(52.dp)
                    )
                    Text(
                        text = "Sign in with Google to see ${uiState.activeSectionTitle}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = TvPrimaryWhite
                    )
                    Text(
                        text = "Uses Google's official TV Device Code login with QR pairing.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TvSecondaryText
                    )
                    Button(
                        onClick = onAccountClick,
                        modifier = Modifier.focusRequester(firstContentFocusRequester),
                        colors = ButtonDefaults.colors(
                            containerColor = TvPrimaryRed,
                            contentColor = Color.White,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Text("Open Google Sign-In", style = MaterialTheme.typography.titleMedium)
                    }
                }
            } else {
                if (uiState.errorMessage != null) {
                    ErrorBanner(
                        message = uiState.errorMessage!!,
                        isRateLimited = uiState.isRateLimitedError,
                        onRetry = viewModel::retry,
                        retryFocusRequester = retryFocusRequester
                    )
                }

                when {
                    uiState.isLoading -> {
                        VideoGridSkeleton(modifier = Modifier.weight(1f))
                    }

                    uiState.activeTab == HomeTab.RECOMMENDED && uiState.forYouSections.isNotEmpty() -> {
                        LazyColumn(
                            state = forYouListState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = 24.dp,
                                end = 24.dp,
                                top = 8.dp,
                                bottom = 32.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            items(
                                items = uiState.forYouSections,
                                key = { it.key }
                            ) { section ->
                                when (section) {
                                    is ForYouSection.VideoRow -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                                        ) {
                                            section.videos.forEachIndexed { colIndex, video ->
                                                val globalIndex = section.startIndex + colIndex
                                                val isFirstCard = globalIndex == 0

                                                val cardMod = Modifier
                                                    .weight(1f)
                                                    .then(
                                                        if (colIndex == 0) {
                                                            Modifier.onPreviewKeyEvent { keyEvent ->
                                                                if (keyEvent.type == KeyEventType.KeyDown &&
                                                                    keyEvent.key == Key.DirectionLeft
                                                                ) {
                                                                    previewManager.stop()
                                                                    runCatching { railFocusRequester.requestFocus() }
                                                                    true
                                                                } else {
                                                                    false
                                                                }
                                                            }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .then(
                                                        if (isFirstCard) {
                                                            Modifier.focusRequester(firstContentFocusRequester)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )

                                                val isPreviewActive = previewState.activeVideoId == video.id
                                                VideoCard(
                                                    video = video,
                                                    progressFraction = uiState.progressByVideoId[video.id] ?: 0f,
                                                    previewPlayer = if (isPreviewActive) previewManager.exoPlayer else null,
                                                    isPreviewActive = isPreviewActive,
                                                    isPreviewReady = isPreviewActive && previewState.isReady,
                                                    onClick = {
                                                        previewManager.stop()
                                                        viewModel.rememberFocusedIndex(globalIndex)
                                                        onVideoClick(video)
                                                    },
                                                    onFocused = {
                                                        viewModel.rememberFocusedIndex(globalIndex)
                                                        previewManager.onVideoFocused(video)
                                                    },
                                                    modifier = cardMod
                                                )
                                            }
                                            // Keep card widths aligned when final row has < 3 videos.
                                            repeat(3 - section.videos.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }

                                    is ForYouSection.ShortsShelf -> {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(TvSurface.copy(alpha = 0.45f))
                                                .padding(vertical = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(26.dp)
                                                        .background(TvPrimaryRed, RoundedCornerShape(7.dp)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Whatshot,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                Text(
                                                    text = section.title,
                                                    style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = TvPrimaryWhite
                                                )
                                            }

                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 14.dp),
                                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                                            ) {
                                                items(
                                                    items = section.shorts,
                                                    key = { "${section.key}_${it.id}" }
                                                ) { short ->
                                                    val idx = section.shorts.indexOf(short)
                                                    ShortsCard(
                                                        video = short,
                                                        onClick = {
                                                            previewManager.stop()
                                                            val fullPool = (section.shorts + uiState.shortsPool).distinctBy { it.id }
                                                            onShortsClick(fullPool, short.id)
                                                        },
                                                        onFocused = { previewManager.stop() },
                                                        cardWidth = 148.dp,
                                                        modifier = if (idx == 0) {
                                                            Modifier.onPreviewKeyEvent { keyEvent ->
                                                                if (keyEvent.type == KeyEventType.KeyDown &&
                                                                    keyEvent.key == Key.DirectionLeft
                                                                ) {
                                                                    runCatching { railFocusRequester.requestFocus() }
                                                                    true
                                                                } else {
                                                                    false
                                                                }
                                                            }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (uiState.isLoadingMore) {
                                item(key = "for_you_loading_more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = TvPrimaryRed,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    uiState.videos.isNotEmpty() -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = gridState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = 24.dp,
                                end = 24.dp,
                                top = 8.dp,
                                bottom = 32.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            itemsIndexed(
                                items = uiState.videos,
                                key = { _, item -> item.id }
                            ) { index, video ->
                                val isFirstCard = index == 0
                                val isLeftColumn = index % 3 == 0
                                val isPreviewActive = previewState.activeVideoId == video.id

                                VideoCard(
                                    video = video,
                                    progressFraction = uiState.progressByVideoId[video.id] ?: 0f,
                                    previewPlayer = if (isPreviewActive) previewManager.exoPlayer else null,
                                    isPreviewActive = isPreviewActive,
                                    isPreviewReady = isPreviewActive && previewState.isReady,
                                    onClick = {
                                        previewManager.stop()
                                        viewModel.rememberFocusedIndex(index)
                                        onVideoClick(video)
                                    },
                                    onFocused = {
                                        viewModel.rememberFocusedIndex(index)
                                        previewManager.onVideoFocused(video)
                                    },
                                    modifier = Modifier
                                        .then(
                                            if (isLeftColumn) {
                                                Modifier.onPreviewKeyEvent { keyEvent ->
                                                    if (keyEvent.type == KeyEventType.KeyDown &&
                                                        keyEvent.key == Key.DirectionLeft
                                                    ) {
                                                        previewManager.stop()
                                                        runCatching { railFocusRequester.requestFocus() }
                                                        true
                                                    } else {
                                                        false
                                                    }
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .then(
                                            if (isFirstCard) {
                                                Modifier.focusRequester(firstContentFocusRequester)
                                            } else {
                                                Modifier
                                            }
                                        )
                                )
                            }

                            if (uiState.isLoadingMore) {
                                item(span = { GridItemSpan(3) }) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = TvPrimaryRed,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
