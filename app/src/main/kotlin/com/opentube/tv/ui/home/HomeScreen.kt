package com.opentube.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.opentube.tv.OpenTubeApp
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.ui.home.components.ErrorBanner
import com.opentube.tv.ui.home.components.TvTopSearchBar
import com.opentube.tv.ui.home.components.VideoCard
import com.opentube.tv.ui.home.components.VideoGridSkeleton
import com.opentube.tv.ui.theme.TvBackground
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSecondaryText
import com.opentube.tv.ui.theme.TvSponsorAccent
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onVideoClick: (VideoItem) -> Unit,
    onAccountClick: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as OpenTubeApp
    val availableUpdate by app.appUpdateChecker.availableUpdate.collectAsStateWithLifecycle()
    val isDownloadingUpdate by app.appUpdateChecker.isDownloading.collectAsStateWithLifecycle()
    val updateError by app.appUpdateChecker.updateError.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()

    val searchPillFocusRequester = remember { FocusRequester() }
    val firstGridItemFocusRequester = remember { FocusRequester() }
    val retryFocusRequester = remember { FocusRequester() }

    // Only auto-move focus into the grid when a feed explicitly requests it
    // (initial launch or search submission) so tab navigation never steals focus.
    LaunchedEffect(uiState.focusGridRequestToken) {
        if (uiState.focusGridRequestToken > 0 && uiState.videos.isNotEmpty()) {
            runCatching { firstGridItemFocusRequester.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvBackground)
    ) {
        TvTopSearchBar(
            activeTab = uiState.activeTab,
            authState = authState,
            query = uiState.query,
            onSelectTab = { tab -> viewModel.selectTab(tab, focusGridWhenDone = false) },
            onQueryChange = viewModel::onQueryChanged,
            onSubmitSearch = { viewModel.submitSearch() },
            onRefreshClick = viewModel::retry,
            onAccountClick = onAccountClick,
            searchPillFocusRequester = searchPillFocusRequester
        )

        if (availableUpdate != null) {
            val update = availableUpdate!!
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(TvSurfaceElevated)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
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

        Text(
            text = uiState.activeSectionTitle,
            style = MaterialTheme.typography.headlineMedium,
            color = TvPrimaryWhite,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp, vertical = 6.dp)
        )

        if (uiState.requiresSignIn) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp, vertical = 28.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvSurface)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AccountCircle,
                    contentDescription = null,
                    tint = TvSecondaryText,
                    modifier = Modifier.size(56.dp)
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
                uiState.videos.isNotEmpty() -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = 40.dp,
                            end = 40.dp,
                            top = 12.dp,
                            bottom = 36.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        itemsIndexed(
                            items = uiState.videos,
                            key = { _, item -> item.id }
                        ) { index, video ->
                            val isRestoreTarget = index == uiState.lastFocusedIndex ||
                                (uiState.lastFocusedIndex >= uiState.videos.size && index == 0)

                            VideoCard(
                                video = video,
                                progressFraction = uiState.progressByVideoId[video.id] ?: 0f,
                                onClick = {
                                    viewModel.rememberFocusedIndex(index)
                                    onVideoClick(video)
                                },
                                onFocused = { viewModel.rememberFocusedIndex(index) },
                                modifier = if (isRestoreTarget) {
                                    Modifier.focusRequester(firstGridItemFocusRequester)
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
}
