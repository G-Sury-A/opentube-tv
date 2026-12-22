package com.opentube.tv.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.opentube.tv.OpenTubeApp
import com.opentube.tv.data.auth.AuthState
import com.opentube.tv.data.model.SearchFilter
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.ranking.RecommendationEngine
import com.opentube.tv.ui.home.HomeTab
import com.opentube.tv.ui.home.VideoPreviewManager
import com.opentube.tv.ui.home.components.ErrorBanner
import com.opentube.tv.ui.home.components.ShortsCard
import com.opentube.tv.ui.home.components.SideRailDestination
import com.opentube.tv.ui.home.components.TvSideNavRail
import com.opentube.tv.ui.home.components.VideoCard
import com.opentube.tv.ui.home.components.VideoGridSkeleton
import com.opentube.tv.ui.theme.TvBackground
import com.opentube.tv.ui.theme.TvBorderSubtle
import com.opentube.tv.ui.theme.TvFocusRing
import com.opentube.tv.ui.theme.TvMutedText
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSecondaryText
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    authState: AuthState,
    onSelectHomeTab: (HomeTab) -> Unit,
    onShortsClick: (List<VideoItem>, String) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onAccountClick: () -> Unit,
    onOpenShortsFromRail: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as OpenTubeApp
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

    var isEditing by remember { mutableStateOf(false) }
    var openSoftKeyboardOnEdit by remember { mutableStateOf(true) }
    var hasEnteredEditOnce by remember { mutableStateOf(false) }
    var focusSearchButtonOnExit by remember { mutableStateOf(false) }
    var isSearchPanelExpanded by remember { mutableStateOf(true) }
    var focusFirstResultOnCollapse by remember { mutableStateOf(false) }
    var textFieldValue by remember { mutableStateOf(TextFieldValue(uiState.query, TextRange(uiState.query.length))) }

    LaunchedEffect(uiState.query) {
        if (uiState.query != textFieldValue.text) {
            textFieldValue = TextFieldValue(uiState.query, TextRange(uiState.query.length))
        }
    }

    val railFocusRequester = remember { FocusRequester() }
    val searchBoxFocusRequester = remember { FocusRequester() }
    val searchButtonFocusRequester = remember { FocusRequester() }
    val collapsedSearchIconFocusRequester = remember { FocusRequester() }
    val textFieldFocusRequester = remember { FocusRequester() }
    val firstResultFocusRequester = remember { FocusRequester() }
    val retryFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val gridState = rememberLazyGridState()

    fun expandSearchPanel() {
        isSearchPanelExpanded = true
        focusFirstResultOnCollapse = false
    }

    fun executeAndCollapse(queryOverride: String? = null) {
        val target = (queryOverride ?: uiState.query).trim()
        if (target.isEmpty()) return
        isEditing = false
        keyboardController?.hide()
        isSearchPanelExpanded = false
        focusFirstResultOnCollapse = true
        viewModel.submitSearch(target)
    }

    BackHandler(enabled = isEditing) {
        isEditing = false
        focusSearchButtonOnExit = false
        keyboardController?.hide()
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { searchBoxFocusRequester.requestFocus() }
    }

    LaunchedEffect(isSearchPanelExpanded) {
        if (isSearchPanelExpanded) {
            withFrameNanos { }
            runCatching { searchBoxFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(isSearchPanelExpanded, uiState.isSearching, uiState.results.size) {
        if (!isSearchPanelExpanded && focusFirstResultOnCollapse && !uiState.isSearching) {
            withFrameNanos { }
            if (uiState.results.isNotEmpty()) {
                runCatching { firstResultFocusRequester.requestFocus() }
            } else {
                runCatching { collapsedSearchIconFocusRequester.requestFocus() }
            }
            focusFirstResultOnCollapse = false
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            hasEnteredEditOnce = true
            textFieldValue = TextFieldValue(uiState.query, TextRange(uiState.query.length))
            withFrameNanos { }
            runCatching { textFieldFocusRequester.requestFocus() }
            if (openSoftKeyboardOnEdit) {
                keyboardController?.show()
            } else {
                keyboardController?.hide()
            }
        } else if (hasEnteredEditOnce && isSearchPanelExpanded) {
            withFrameNanos { }
            if (focusSearchButtonOnExit) {
                focusSearchButtonOnExit = false
                runCatching { searchButtonFocusRequester.requestFocus() }
            } else {
                runCatching { searchBoxFocusRequester.requestFocus() }
            }
        }
    }

    // Endless pagination for search results.
    LaunchedEffect(gridState, uiState.canLoadMore, uiState.isLoadingMore) {
        snapshotFlow {
            val layoutInfo = gridState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = layoutInfo.totalItemsCount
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
            activeDestination = SideRailDestination.SEARCH,
            authState = authState,
            onSelectTab = onSelectHomeTab,
            onSearchClick = {
                expandSearchPanel()
                runCatching { searchBoxFocusRequester.requestFocus() }
            },
            onShortsClick = onOpenShortsFromRail,
            onAccountClick = onAccountClick,
            onRefreshClick = viewModel::retry,
            onMoveRightToContent = {
                previewManager.stop()
                if (isSearchPanelExpanded) {
                    runCatching { searchBoxFocusRequester.requestFocus(); true }.getOrDefault(false)
                } else {
                    runCatching { collapsedSearchIconFocusRequester.requestFocus(); true }.getOrDefault(false)
                }
            },
            onRailFocusChanged = { hasFocus ->
                if (hasFocus) previewManager.stop()
            },
            activeItemFocusRequester = railFocusRequester
        )

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 18.dp, end = 24.dp, top = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isSearchPanelExpanded) 20.dp else 0.dp)
        ) {
            // Left Search Pane — collapses automatically once a search is submitted
            AnimatedVisibility(
                visible = isSearchPanelExpanded || uiState.submittedQuery.isBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .width(292.dp)
                        .fillMaxHeight()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown || isEditing) {
                                return@onPreviewKeyEvent false
                            }
                            if (keyEvent.key == Key.DirectionLeft) {
                                runCatching { railFocusRequester.requestFocus() }
                                true
                            } else {
                                false
                            }
                        },
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Search",
                            style = MaterialTheme.typography.headlineMedium,
                            color = TvPrimaryWhite
                        )
                        if (uiState.submittedQuery.isNotBlank()) {
                            Button(
                                onClick = {
                                    isEditing = false
                                    keyboardController?.hide()
                                    isSearchPanelExpanded = false
                                    focusFirstResultOnCollapse = true
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.colors(
                                    containerColor = TvSurface,
                                    contentColor = TvSecondaryText,
                                    focusedContainerColor = TvPrimaryWhite,
                                    focusedContentColor = Color.Black
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Close search panel",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // D-pad friendly Search Box
                    if (!isEditing) {
                        Surface(
                            onClick = {
                                openSoftKeyboardOnEdit = true
                                isEditing = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .focusRequester(searchBoxFocusRequester)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    val unicode = keyEvent.nativeKeyEvent.unicodeChar
                                    if (unicode in 32..126 && keyEvent.key != Key.Enter && keyEvent.key != Key.NumPadEnter) {
                                        val updated = uiState.query + unicode.toChar()
                                        textFieldValue = TextFieldValue(updated, TextRange(updated.length))
                                        viewModel.onQueryChanged(updated)
                                        openSoftKeyboardOnEdit = false
                                        isEditing = true
                                        true
                                    } else if (keyEvent.key == Key.Backspace && uiState.query.isNotEmpty()) {
                                        val updated = uiState.query.dropLast(1)
                                        textFieldValue = TextFieldValue(updated, TextRange(updated.length))
                                        viewModel.onQueryChanged(updated)
                                        openSoftKeyboardOnEdit = false
                                        isEditing = true
                                        true
                                    } else {
                                        false
                                    }
                                },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = TvSurface,
                                contentColor = TvPrimaryWhite,
                                focusedContainerColor = TvSurfaceElevated,
                                focusedContentColor = TvPrimaryWhite
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, TvBorderSubtle), shape = RoundedCornerShape(12.dp)),
                                focusedBorder = Border(BorderStroke(2.dp, TvFocusRing), shape = RoundedCornerShape(12.dp))
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = "Search",
                                    tint = TvSecondaryText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = uiState.query.ifBlank { "Type to search..." },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (uiState.query.isBlank()) TvMutedText else TvPrimaryWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(TvSurfaceElevated)
                                .border(BorderStroke(2.dp, TvFocusRing), RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = TvPrimaryWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (uiState.query.isEmpty()) {
                                        Text(
                                            text = "Search videos & shorts...",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = TvMutedText
                                        )
                                    }
                                    BasicTextField(
                                        value = textFieldValue,
                                        onValueChange = { next ->
                                            textFieldValue = next
                                            if (next.text != uiState.query) {
                                                viewModel.onQueryChanged(next.text)
                                            }
                                        },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TvPrimaryWhite),
                                        cursorBrush = SolidColor(TvPrimaryRed),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(
                                            onSearch = { executeAndCollapse() }
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(textFieldFocusRequester)
                                            .onPreviewKeyEvent { keyEvent ->
                                                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                                when (keyEvent.key) {
                                                    Key.Back, Key.Escape -> {
                                                        focusSearchButtonOnExit = false
                                                        isEditing = false
                                                        keyboardController?.hide()
                                                        true
                                                    }
                                                    Key.DirectionDown -> {
                                                        focusSearchButtonOnExit = true
                                                        isEditing = false
                                                        keyboardController?.hide()
                                                        true
                                                    }
                                                    Key.Enter, Key.NumPadEnter -> {
                                                        executeAndCollapse()
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            }
                                    )
                                }
                            }
                        }
                    }

                    // Action buttons row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { executeAndCollapse() },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(searchButtonFocusRequester),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            colors = ButtonDefaults.colors(
                                containerColor = TvPrimaryRed,
                                contentColor = Color.White,
                                focusedContainerColor = TvPrimaryWhite,
                                focusedContentColor = Color.Black
                            )
                        ) {
                            Text("Search", style = MaterialTheme.typography.titleMedium)
                        }

                        if (uiState.query.isNotBlank()) {
                            Button(
                                onClick = {
                                    isEditing = false
                                    keyboardController?.hide()
                                    viewModel.clearQuery()
                                    runCatching { searchBoxFocusRequester.requestFocus() }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                colors = ButtonDefaults.colors(
                                    containerColor = TvSurface,
                                    contentColor = TvSecondaryText,
                                    focusedContainerColor = TvPrimaryWhite,
                                    focusedContentColor = Color.Black
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (uiState.query.trim().length >= 2) "Suggestions" else "Recent",
                            style = MaterialTheme.typography.titleMedium,
                            color = TvSecondaryText
                        )
                        if (uiState.isLoadingSuggestions) {
                            CircularProgressIndicator(
                                color = TvPrimaryRed,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(uiState.suggestions, key = { it }) { suggestion ->
                            Surface(
                                onClick = { executeAndCollapse(suggestion) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = TvSurface.copy(alpha = 0.85f),
                                    contentColor = TvPrimaryWhite,
                                    focusedContainerColor = TvPrimaryWhite,
                                    focusedContentColor = Color.Black
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    focusedBorder = Border(BorderStroke(1.5.dp, TvFocusRing), shape = RoundedCornerShape(10.dp))
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (uiState.query.trim().length >= 2) {
                                            Icons.Filled.Search
                                        } else {
                                            Icons.Filled.History
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = suggestion,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Right Results Pane — expands to full width once the search pane collapses
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!isSearchPanelExpanded && uiState.submittedQuery.isNotBlank()) {
                        Surface(
                            onClick = { expandSearchPanel() },
                            modifier = Modifier
                                .height(38.dp)
                                .focusRequester(collapsedSearchIconFocusRequester)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionLeft) {
                                        runCatching { railFocusRequester.requestFocus() }
                                        true
                                    } else {
                                        false
                                    }
                                },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(19.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = TvSurfaceElevated,
                                contentColor = TvPrimaryWhite,
                                focusedContainerColor = TvPrimaryWhite,
                                focusedContentColor = Color.Black
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, TvBorderSubtle), shape = RoundedCornerShape(19.dp)),
                                focusedBorder = Border(BorderStroke(2.dp, TvFocusRing), shape = RoundedCornerShape(19.dp))
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = "Edit search",
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = uiState.submittedQuery,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchFilter.entries.forEach { filter ->
                            val isSelected = filter == uiState.activeFilter
                            Button(
                                onClick = { viewModel.selectFilter(filter) },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                colors = ButtonDefaults.colors(
                                    containerColor = if (isSelected) TvPrimaryRed else TvSurface,
                                    contentColor = if (isSelected) Color.White else TvSecondaryText,
                                    focusedContainerColor = TvPrimaryWhite,
                                    focusedContentColor = Color.Black
                                ),
                                scale = ButtonDefaults.scale(focusedScale = 1.05f)
                            ) {
                                Text(text = filter.label, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }

                if (uiState.errorMessage != null) {
                    ErrorBanner(
                        message = uiState.errorMessage!!,
                        isRateLimited = uiState.isRateLimitedError,
                        onRetry = viewModel::retry,
                        retryFocusRequester = retryFocusRequester
                    )
                }

                when {
                    uiState.isSearching -> {
                        VideoGridSkeleton(modifier = Modifier.weight(1f))
                    }
                    uiState.submittedQuery.isBlank() -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(TvSurface.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = TvSecondaryText,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "Pick a suggestion or type a query",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TvPrimaryWhite
                                )
                            }
                        }
                    }
                    uiState.results.isNotEmpty() -> {
                        val isShortsTab = uiState.activeFilter == SearchFilter.SHORTS
                        val columns = when {
                            isShortsTab && !isSearchPanelExpanded -> 5
                            isShortsTab -> 3
                            !isSearchPanelExpanded -> 3
                            else -> 2
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = gridState,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(
                                items = uiState.results,
                                key = { _, item -> item.id }
                            ) { index, item ->
                                val isLeftColumn = !isSearchPanelExpanded && (index % columns == 0)
                                val itemMod = Modifier
                                    .then(
                                        if (isLeftColumn) {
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
                                    .then(
                                        if (index == 0) {
                                            Modifier.focusRequester(firstResultFocusRequester)
                                        } else {
                                            Modifier
                                        }
                                    )

                                if (isShortsTab) {
                                    ShortsCard(
                                        video = item,
                                        onClick = {
                                            val shortsList = uiState.results.ifEmpty { viewModel.currentShortsResults() }
                                            onShortsClick(shortsList, item.id)
                                        },
                                        cardWidth = if (!isSearchPanelExpanded) 160.dp else 172.dp,
                                        modifier = itemMod
                                    )
                                } else {
                                    val isPreviewActive = previewState.activeVideoId == item.id
                                    VideoCard(
                                        video = item,
                                        previewPlayer = if (isPreviewActive) previewManager.exoPlayer else null,
                                        isPreviewActive = isPreviewActive,
                                        isPreviewReady = isPreviewActive && previewState.isReady,
                                        onClick = {
                                            previewManager.stop()
                                            if (RecommendationEngine.isShortCandidate(item) && item.isShort) {
                                                val shortsList = viewModel.currentShortsResults().ifEmpty { listOf(item) }
                                                onShortsClick(shortsList, item.id)
                                            } else {
                                                onVideoClick(item)
                                            }
                                        },
                                        onFocused = { previewManager.onVideoFocused(item) },
                                        modifier = itemMod
                                    )
                                }
                            }

                            if (uiState.isLoadingMore) {
                                item(span = { GridItemSpan(columns) }) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = TvPrimaryRed,
                                            modifier = Modifier.size(28.dp)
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
