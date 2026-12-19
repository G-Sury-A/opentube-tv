package com.opentube.tv.ui.player

import android.app.Activity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.opentube.tv.ui.player.components.PlayerControlsOverlay
import com.opentube.tv.ui.player.components.SeekIndicatorOverlay
import com.opentube.tv.ui.player.components.SponsorSkipToast
import com.opentube.tv.ui.theme.TvErrorAccent
import com.opentube.tv.ui.theme.TvErrorBg
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSurfaceElevated

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    videoId: String,
    initialTitle: String,
    initialChannel: String,
    viewModel: PlayerViewModel,
    onExit: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val rootFocusRequester = remember { FocusRequester() }
    val errorRetryFocusRequester = remember { FocusRequester() }

    LaunchedEffect(videoId) {
        viewModel.loadVideo(videoId, initialTitle, initialChannel)
    }

    // Keep screen awake while playing; release cleanly on exit.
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

    // Restore root D-pad focus whenever overlay hides, or focus retry button on error.
    LaunchedEffect(uiState.isOverlayVisible, uiState.errorMessage) {
        runCatching {
            when {
                uiState.errorMessage != null -> errorRetryFocusRequester.requestFocus()
                !uiState.isOverlayVisible -> rootFocusRequester.requestFocus()
            }
        }
    }

    val handleBack = {
        when {
            uiState.errorMessage != null -> {
                viewModel.releasePlayer()
                onExit()
            }
            uiState.isQualityMenuOpen -> viewModel.closeQualityMenu()
            uiState.isOverlayVisible -> viewModel.hideOverlay()
            else -> {
                viewModel.releasePlayer()
                onExit()
            }
        }
    }

    BackHandler(onBack = handleBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                if (!uiState.isOverlayVisible && uiState.errorMessage == null) {
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                            viewModel.togglePlayPause(brieflyShowOverlay = true)
                            true
                        }
                        Key.DirectionLeft, Key.MediaRewind -> {
                            viewModel.seekBy(-10_000L)
                            true
                        }
                        Key.DirectionRight, Key.MediaFastForward -> {
                            viewModel.seekBy(10_000L)
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown -> {
                            viewModel.showOverlay()
                            true
                        }
                        Key.Back, Key.Escape -> {
                            handleBack()
                            true
                        }
                        else -> false
                    }
                } else {
                    when (event.key) {
                        Key.Back, Key.Escape -> {
                            handleBack()
                            true
                        }
                        Key.MediaPlayPause -> {
                            viewModel.togglePlayPause(brieflyShowOverlay = false)
                            true
                        }
                        Key.MediaRewind -> {
                            viewModel.seekBy(-10_000L)
                            true
                        }
                        Key.MediaFastForward -> {
                            viewModel.seekBy(10_000L)
                            true
                        }
                        else -> {
                            viewModel.resetOverlayAutoHideTimer()
                            false
                        }
                    }
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = viewModel.exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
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
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(56.dp)
            )
        }

        SeekIndicatorOverlay(
            seekLabel = uiState.seekIndicatorText,
            modifier = Modifier.align(Alignment.Center)
        )

        SponsorSkipToast(
            message = uiState.sponsorToastMessage,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 32.dp, end = 48.dp)
        )

        PlayerControlsOverlay(
            visible = uiState.isOverlayVisible && uiState.errorMessage == null,
            title = uiState.title,
            channelName = uiState.channelName,
            isPlaying = uiState.isPlaying,
            currentPositionMs = uiState.currentPositionMs,
            durationMs = uiState.durationMs,
            selectedQuality = uiState.selectedQuality,
            activeStreamBadge = uiState.activeStreamBadge,
            isQualityMenuOpen = uiState.isQualityMenuOpen,
            onPlayPause = { viewModel.togglePlayPause(brieflyShowOverlay = false) },
            onSeekBackward = { viewModel.seekBy(-10_000L) },
            onSeekForward = { viewModel.seekBy(10_000L) },
            onToggleQualityMenu = viewModel::toggleQualityMenu,
            onSelectQuality = viewModel::selectQuality,
            onAnyInteraction = { viewModel.resetOverlayAutoHideTimer() }
        )

        if (uiState.errorMessage != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvErrorBg)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = if (uiState.isRateLimitedError) {
                        "HTTP 403 / Playback Restricted"
                    } else {
                        "Playback Error"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = TvErrorAccent
                )
                Text(
                    text = uiState.errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TvPrimaryWhite
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(
                        onClick = viewModel::retry,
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
                        onClick = {
                            viewModel.releasePlayer()
                            onExit()
                        },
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
