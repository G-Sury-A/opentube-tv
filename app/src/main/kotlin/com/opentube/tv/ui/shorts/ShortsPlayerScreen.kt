package com.opentube.tv.ui.shorts

import android.app.Activity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.opentube.tv.ui.theme.TvErrorAccent
import com.opentube.tv.ui.theme.TvErrorBg
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSurfaceElevated
import kotlinx.coroutines.launch

/**
 * Full-screen TV Shorts player with centered vertical playback, minimal right-side
 * caption & channel name, and D-pad Up/Down scrolling via [VerticalPager].
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortsPlayerScreen(
    startVideoId: String,
    viewModel: ShortsPlayerViewModel,
    onExit: () -> Unit
) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val rootFocusRequester = remember { FocusRequester() }
    val errorRetryFocusRequester = remember { FocusRequester() }

    val initialPage = remember(startVideoId, queue.size) {
        queue.indexOfFirst { it.id == startVideoId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { queue.size.coerceAtLeast(1) }
    )

    LaunchedEffect(Unit) {
        runCatching { rootFocusRequester.requestFocus() }
    }

    LaunchedEffect(pagerState.settledPage, queue.size) {
        val current = queue.getOrNull(pagerState.settledPage)
        if (current != null) {
            viewModel.playShort(current, pagerState.settledPage)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        if (uiState.errorMessage != null) {
            runCatching { errorRetryFocusRequester.requestFocus() }
        } else {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    DisposableEffect(activity, uiState.isPlaying) {
        val window = activity?.window
        if (uiState.isPlaying) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.releasePlayer()
        }
    }

    val exitCleanly = {
        viewModel.releasePlayer()
        onExit()
    }

    BackHandler(onBack = exitCleanly)

    fun scrollToNext() {
        if (pagerState.currentPage < queue.lastIndex) {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
        }
    }

    fun scrollToPrev() {
        if (pagerState.currentPage > 0) {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF06070B))
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Back, Key.Escape -> {
                        exitCleanly()
                        true
                    }
                    Key.DirectionDown -> {
                        if (uiState.errorMessage == null) {
                            scrollToNext()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionUp -> {
                        if (uiState.errorMessage == null) {
                            scrollToPrev()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                        if (uiState.errorMessage == null) {
                            viewModel.togglePlayPause()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionLeft, Key.MediaRewind -> {
                        viewModel.seekBy(-5_000L)
                        true
                    }
                    Key.DirectionRight, Key.MediaFastForward -> {
                        viewModel.seekBy(5_000L)
                        true
                    }
                    else -> false
                }
            }
    ) {
        if (queue.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No Shorts loaded.", color = TvPrimaryWhite, style = MaterialTheme.typography.headlineMedium)
            }
            return@Box
        }

        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val short = queue[page]
            val isActivePage = page == pagerState.settledPage

            Box(modifier = Modifier.fillMaxSize()) {
                // Soft ambient backdrop derived from the thumbnail
                AsyncImage(
                    model = short.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.22f,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xE606070B),
                                    Color(0x8806070B),
                                    Color(0xE606070B)
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Empty balanced left side so the Short stays dead-center.
                    Spacer(modifier = Modifier.weight(1f))

                    // Centered slightly wider vertical Short frame
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(9f / 14.5f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isActivePage) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        player = viewModel.exoPlayer
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        isFocusable = false
                                        isFocusableInTouchMode = false
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                    }
                                },
                                update = { view ->
                                    if (view.player !== viewModel.exoPlayer) {
                                        view.player = viewModel.exoPlayer
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            if (uiState.isLoadingStreams || uiState.isBuffering) {
                                CircularProgressIndicator(
                                    color = TvPrimaryRed,
                                    modifier = Modifier.size(44.dp)
                                )
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = uiState.statusToast != null,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .background(Color(0xBB0B0D12), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = uiState.statusToast.orEmpty(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TvPrimaryWhite
                                    )
                                }
                            }
                        } else {
                            AsyncImage(
                                model = short.thumbnailUrl,
                                contentDescription = short.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    // Right side: ONLY caption and channel name
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 28.dp, end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = short.title,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TvPrimaryWhite,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = short.channelName,
                            style = MaterialTheme.typography.titleLarge,
                            color = TvPrimaryWhite.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (uiState.errorMessage != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvErrorBg)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (uiState.isRateLimitedError) "HTTP 403 / Restricted Short" else "Short Playback Error",
                    style = MaterialTheme.typography.titleLarge,
                    color = TvErrorAccent
                )
                Text(
                    text = uiState.errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TvPrimaryWhite
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = viewModel::retryCurrent,
                        modifier = Modifier.focusRequester(errorRetryFocusRequester),
                        colors = ButtonDefaults.colors(
                            containerColor = TvErrorAccent,
                            contentColor = Color.Black,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Text("Retry", style = MaterialTheme.typography.titleMedium)
                    }
                    Button(
                        onClick = { scrollToNext() },
                        colors = ButtonDefaults.colors(
                            containerColor = TvPrimaryRed,
                            contentColor = Color.White,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Text("Next Short", style = MaterialTheme.typography.titleMedium)
                    }
                    Button(
                        onClick = exitCleanly,
                        colors = ButtonDefaults.colors(
                            containerColor = TvSurfaceElevated,
                            contentColor = TvPrimaryWhite,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Text("Back", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
