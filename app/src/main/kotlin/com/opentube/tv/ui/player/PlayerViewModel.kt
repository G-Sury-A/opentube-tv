package com.opentube.tv.ui.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.opentube.tv.core.config.InnerTubeConfig
import com.opentube.tv.data.extractor.StreamError
import com.opentube.tv.data.extractor.StreamRepository
import com.opentube.tv.data.extractor.StreamResult
import com.opentube.tv.data.history.UserAffinityStore
import com.opentube.tv.data.history.WatchHistoryStore
import com.opentube.tv.data.model.QualityOption
import com.opentube.tv.data.model.SelectedPlaybackSource
import com.opentube.tv.data.model.SponsorSegment
import com.opentube.tv.data.model.VideoStreams
import com.opentube.tv.data.sponsorblock.SponsorBlockRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

data class PlayerUiState(
    val videoId: String = "",
    val title: String = "",
    val channelName: String = "",
    val isLoadingStreams: Boolean = true,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val selectedQuality: QualityOption = QualityOption.AUTO,
    val activeStreamBadge: String = "",
    val isOverlayVisible: Boolean = false,
    val isQualityMenuOpen: Boolean = false,
    val seekIndicatorText: String? = null,
    val sponsorToastMessage: String? = null,
    val errorMessage: String? = null,
    val isRateLimitedError: Boolean = false
)

@OptIn(UnstableApi::class)
class PlayerViewModel(
    appContext: Context,
    private val streamRepository: StreamRepository,
    private val sponsorBlockRepository: SponsorBlockRepository,
    private val watchHistoryStore: WatchHistoryStore,
    private val userAffinityStore: UserAffinityStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    // Cap Auto quality to the TV's actual display height (e.g., 1080p on a 1080p TV)
    // so playback stays smooth instead of choking on oversized 4K streams.
    private val maxAutoHeight: Int = appContext.resources.displayMetrics.heightPixels
        .coerceIn(720, 2160)

    private val httpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(InnerTubeConfig.DEFAULT_USER_AGENT)
        .setDefaultRequestProperties(InnerTubeConfig.streamPlaybackHeaders())
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(true)

    private val mobileHttpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(InnerTubeConfig.INNERTUBE_USER_AGENT)
        .setDefaultRequestProperties(InnerTubeConfig.mobilePlaybackHeaders())
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(true)

    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 15_000,
            /* maxBufferMs = */ 50_000,
            /* bufferForPlaybackMs = */ 1_500,
            /* bufferForPlaybackAfterRebufferMs = */ 3_000
        )
        .build()

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext.applicationContext)
        .setLoadControl(loadControl)
        .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
        .setHandleAudioBecomingNoisy(true)
        .build()

    private var extractedStreams: VideoStreams? = null
    private var sponsorSegments: List<SponsorSegment> = emptyList()
    private val skippedSegmentIds = mutableSetOf<String>()

    private var positionMonitorJob: Job? = null
    private var overlayHideJob: Job? = null
    private var seekIndicatorJob: Job? = null
    private var sponsorToastJob: Job? = null
    private var accumulatedSeekSeconds = 0
    private var lastLoadedVideoId: String? = null
    private var lastHistorySaveMs = 0L
    private var currentThumbnailUrl = ""
    private var fallbackAttemptStage = 0
    private var isReleased = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update {
                it.copy(
                    isPlaying = isPlaying,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
            }
            if (!isPlaying) {
                saveHistoryIfReady(force = true)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val isBuffering = playbackState == Player.STATE_BUFFERING
            val duration = exoPlayer.duration.coerceAtLeast(0L)
            _uiState.update {
                it.copy(
                    isBuffering = isBuffering,
                    durationMs = if (duration > 0L) duration else it.durationMs
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "ExoPlayer playback error (stage=$fallbackAttemptStage): ${error.errorCodeName}", error)
            val isHttp403 = error.cause?.message?.contains("403") == true ||
                error.message?.contains("403") == true

            if (isHttp403 && tryAutomaticFallback()) {
                return
            }

            _uiState.update {
                it.copy(
                    isLoadingStreams = false,
                    isBuffering = false,
                    isOverlayVisible = false,
                    isQualityMenuOpen = false,
                    errorMessage = if (isHttp403) {
                        "Stream returned HTTP 403. Try retrying or updating InnerTubeConfig.kt."
                    } else {
                        "Playback failed: ${error.localizedMessage ?: error.errorCodeName}"
                    },
                    isRateLimitedError = isHttp403
                )
            }
        }
    }

    private fun tryAutomaticFallback(): Boolean {
        val currentStreams = extractedStreams
        val videoId = _uiState.value.videoId
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)

        // Stage 0 -> 1: Try adaptive HLS manifest from current extracted streams if available.
        val hlsFallbackUrl = currentStreams?.hlsUrl
        if (fallbackAttemptStage == 0 && !hlsFallbackUrl.isNullOrBlank()) {
            fallbackAttemptStage = 1
            Log.w(TAG, "HTTP 403 detected; retrying via HLS manifest for $videoId")
            val mediaSource = HlsMediaSource.Factory(mobileHttpDataSourceFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(hlsFallbackUrl)))
            exoPlayer.setMediaSource(mediaSource, resumePos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            _uiState.update {
                it.copy(
                    isLoadingStreams = false,
                    isBuffering = true,
                    activeStreamBadge = "HD HLS",
                    errorMessage = null,
                    isRateLimitedError = false
                )
            }
            return true
        }

        // Stage <= 1 -> 2: Query InnerTube ANDROID_VR fallback client and play without Origin/Referer.
        if (fallbackAttemptStage <= 1 && videoId.isNotBlank()) {
            fallbackAttemptStage = 2
            Log.w(TAG, "HTTP 403 detected; retrying via InnerTube fallback client for $videoId")
            _uiState.update {
                it.copy(
                    isLoadingStreams = true,
                    errorMessage = null,
                    isRateLimitedError = false
                )
            }
            viewModelScope.launch {
                when (val result = streamRepository.getFallbackStreams(videoId)) {
                    is StreamResult.Success -> {
                        if (isReleased) return@launch
                        val fallbackStreams = result.data
                        extractedStreams = fallbackStreams
                        preparePlayback(
                            fallbackStreams,
                            _uiState.value.selectedQuality,
                            resumePositionMs = resumePos,
                            autoPlay = true,
                            useMobileFactory = true
                        )
                    }
                    is StreamResult.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoadingStreams = false,
                                isBuffering = false,
                                errorMessage = result.error.message,
                                isRateLimitedError = result.error is StreamError.Http403RateLimited
                            )
                        }
                    }
                }
            }
            return true
        }

        return false
    }

    init {
        exoPlayer.addListener(playerListener)
        startPositionAndSponsorLoop()
    }

    fun loadVideo(videoId: String, initialTitle: String, initialChannel: String) {
        if (lastLoadedVideoId == videoId && extractedStreams != null) return
        lastLoadedVideoId = videoId
        fallbackAttemptStage = 0
        skippedSegmentIds.clear()
        sponsorSegments = emptyList()
        currentThumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        val resumePosMs = watchHistoryStore.getResumePositionMs(videoId)

        _uiState.update {
            it.copy(
                videoId = videoId,
                title = initialTitle,
                channelName = initialChannel,
                isLoadingStreams = true,
                errorMessage = null,
                isRateLimitedError = false,
                selectedQuality = QualityOption.AUTO,
                activeStreamBadge = ""
            )
        }

        // Query SponsorBlock asynchronously so it never blocks video loading.
        viewModelScope.launch {
            sponsorSegments = sponsorBlockRepository.fetchSkipSegments(videoId)
            Log.d(TAG, "Loaded ${sponsorSegments.size} SponsorBlock segments for $videoId")
        }

        viewModelScope.launch {
            when (val result = streamRepository.getStreams(videoId)) {
                is StreamResult.Success -> {
                    if (isReleased) return@launch
                    val streams = result.data
                    extractedStreams = streams
                    val resolvedTitle = streams.title.ifBlank { initialTitle }
                    val resolvedChannel = streams.channelName.ifBlank { initialChannel }
                    val resolvedDurationMs = (streams.durationSeconds * 1000L).coerceAtLeast(0L)
                    _uiState.update {
                        it.copy(
                            title = resolvedTitle,
                            channelName = resolvedChannel,
                            durationMs = resolvedDurationMs
                        )
                    }
                    val startAt = if (streams.isLive) 0L else resumePosMs
                    preparePlayback(streams, QualityOption.AUTO, resumePositionMs = startAt, autoPlay = true)
                    if (startAt >= 5_000L) {
                        showToast("Resumed from ${formatShortTime(startAt)}")
                    }
                }
                is StreamResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingStreams = false,
                            errorMessage = result.error.message,
                            isRateLimitedError = result.error is StreamError.Http403RateLimited
                        )
                    }
                }
            }
        }
    }

    fun retry() {
        val id = _uiState.value.videoId
        if (id.isNotBlank()) {
            lastLoadedVideoId = null
            loadVideo(id, _uiState.value.title, _uiState.value.channelName)
        }
    }

    fun togglePlayPause(brieflyShowOverlay: Boolean = true) {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
        if (brieflyShowOverlay) {
            showOverlay(autoHideMs = OVERLAY_BRIEF_TIMEOUT_MS)
        } else {
            resetOverlayAutoHideTimer()
        }
    }

    fun seekBy(deltaMs: Long) {
        val duration = exoPlayer.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
        val rawTarget = exoPlayer.currentPosition + deltaMs
        val clampedTarget = if (duration > 0L) {
            rawTarget.coerceIn(0L, duration)
        } else {
            rawTarget.coerceAtLeast(0L)
        }
        exoPlayer.seekTo(clampedTarget)
        _uiState.update { it.copy(currentPositionMs = clampedTarget) }

        accumulatedSeekSeconds += (deltaMs / 1000L).toInt()
        val label = if (accumulatedSeekSeconds >= 0) {
            "+${accumulatedSeekSeconds}s"
        } else {
            "${accumulatedSeekSeconds}s"
        }
        _uiState.update { it.copy(seekIndicatorText = label) }

        seekIndicatorJob?.cancel()
        seekIndicatorJob = viewModelScope.launch {
            delay(1_600L)
            accumulatedSeekSeconds = 0
            _uiState.update { it.copy(seekIndicatorText = null) }
        }

        if (_uiState.value.isOverlayVisible) {
            resetOverlayAutoHideTimer()
        }
    }

    fun showOverlay(autoHideMs: Long = OVERLAY_IDLE_TIMEOUT_MS) {
        _uiState.update { it.copy(isOverlayVisible = true) }
        resetOverlayAutoHideTimer(autoHideMs)
    }

    fun hideOverlay() {
        overlayHideJob?.cancel()
        _uiState.update {
            it.copy(
                isOverlayVisible = false,
                isQualityMenuOpen = false
            )
        }
    }

    fun toggleQualityMenu() {
        _uiState.update {
            it.copy(isQualityMenuOpen = !it.isQualityMenuOpen)
        }
        resetOverlayAutoHideTimer()
    }

    fun closeQualityMenu() {
        _uiState.update { it.copy(isQualityMenuOpen = false) }
        resetOverlayAutoHideTimer()
    }

    fun selectQuality(option: QualityOption) {
        val streams = extractedStreams ?: return
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val wasPlaying = exoPlayer.playWhenReady || exoPlayer.isPlaying
        _uiState.update {
            it.copy(
                selectedQuality = option,
                isQualityMenuOpen = false,
                isBuffering = true
            )
        }
        preparePlayback(streams, option, resumePositionMs = resumePos, autoPlay = wasPlaying)
        resetOverlayAutoHideTimer()
    }

    fun resetOverlayAutoHideTimer(timeoutMs: Long = OVERLAY_IDLE_TIMEOUT_MS) {
        overlayHideJob?.cancel()
        overlayHideJob = viewModelScope.launch {
            delay(timeoutMs)
            _uiState.update {
                it.copy(
                    isOverlayVisible = false,
                    isQualityMenuOpen = false
                )
            }
        }
    }

    fun releasePlayer() {
        if (isReleased) return
        saveHistoryIfReady(force = true)
        isReleased = true
        positionMonitorJob?.cancel()
        overlayHideJob?.cancel()
        seekIndicatorJob?.cancel()
        sponsorToastJob?.cancel()
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
    }

    override fun onCleared() {
        super.onCleared()
        releasePlayer()
    }

    private fun preparePlayback(
        streams: VideoStreams,
        quality: QualityOption,
        resumePositionMs: Long,
        autoPlay: Boolean,
        useMobileFactory: Boolean = false
    ) {
        val selection = streams.selectSource(quality, maxAutoHeight = maxAutoHeight)
        if (selection == null) {
            _uiState.update {
                it.copy(
                    isLoadingStreams = false,
                    isBuffering = false,
                    errorMessage = "No playable ad-free streams available for this video."
                )
            }
            return
        }

        val factory = if (useMobileFactory) mobileHttpDataSourceFactory else httpDataSourceFactory
        val mediaSource: MediaSource
        val badge: String

        when (selection) {
            is SelectedPlaybackSource.MergedAdaptive -> {
                val videoSource = ProgressiveMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.video.url)))
                val audioSource = ProgressiveMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.audio.url)))
                mediaSource = MergingMediaSource(videoSource, audioSource)
                badge = "${selection.video.height}p • ${shortCodec(selection.video.codec)}"
                Log.d(TAG, "Preparing MergingMediaSource (maxAuto=$maxAutoHeight, mobile=$useMobileFactory): $badge audio=${selection.audio.codec}")
            }
            is SelectedPlaybackSource.ProgressiveMuxed -> {
                mediaSource = ProgressiveMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.stream.url)))
                badge = "${selection.stream.height}p"
            }
            is SelectedPlaybackSource.Hls -> {
                mediaSource = HlsMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.hlsUrl)))
                badge = "LIVE HLS"
            }
        }

        exoPlayer.setMediaSource(mediaSource, resumePositionMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlay

        _uiState.update {
            it.copy(
                isLoadingStreams = false,
                activeStreamBadge = badge,
                errorMessage = null,
                isRateLimitedError = false
            )
        }
    }

    private fun startPositionAndSponsorLoop() {
        positionMonitorJob?.cancel()
        positionMonitorJob = viewModelScope.launch {
            while (isActive && !isReleased) {
                if (exoPlayer.playbackState != Player.STATE_IDLE) {
                    val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val durMs = exoPlayer.duration.coerceAtLeast(0L)
                    _uiState.update { state ->
                        state.copy(
                            currentPositionMs = posMs,
                            durationMs = if (durMs > 0L) durMs else state.durationMs
                        )
                    }

                    if (exoPlayer.isPlaying) {
                        if (sponsorSegments.isNotEmpty()) {
                            checkAndSkipSponsorSegment(posMs)
                        }
                        saveHistoryIfReady(force = false)
                    }
                }
                delay(250L)
            }
        }
    }

    private fun saveHistoryIfReady(force: Boolean) {
        val state = _uiState.value
        if (state.videoId.isBlank() || state.title.isBlank()) return
        val now = System.currentTimeMillis()
        if (!force && (now - lastHistorySaveMs) < 5_000L) return
        lastHistorySaveMs = now
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.takeIf { it > 0L } ?: state.durationMs
        watchHistoryStore.recordProgress(
            videoId = state.videoId,
            title = state.title,
            channelName = state.channelName,
            thumbnailUrl = currentThumbnailUrl,
            positionMs = pos,
            durationMs = dur
        )
        userAffinityStore.recordVideoWatch(
            videoId = state.videoId,
            channelName = state.channelName,
            title = state.title,
            positionMs = pos,
            durationMs = dur
        )
    }

    private fun checkAndSkipSponsorSegment(positionMs: Long) {
        val match = sponsorSegments.firstOrNull { segment ->
            segment.uuid !in skippedSegmentIds &&
                positionMs >= segment.startMs &&
                positionMs < (segment.endMs - 500L)
        } ?: return

        skippedSegmentIds.add(match.uuid)
        exoPlayer.seekTo(match.endMs)
        showToast(match.displayMessage)
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(sponsorToastMessage = message) }
        sponsorToastJob?.cancel()
        sponsorToastJob = viewModelScope.launch {
            delay(3_000L)
            _uiState.update { it.copy(sponsorToastMessage = null) }
        }
    }

    private fun shortCodec(codec: String): String {
        val lower = codec.lowercase()
        return when {
            lower.contains("avc") || lower.contains("h264") -> "H.264"
            lower.contains("vp9") || lower.contains("vp09") -> "VP9"
            lower.contains("av01") || lower.contains("av1") -> "AV1"
            else -> "HD"
        }
    }

    private fun formatShortTime(millis: Long): String {
        val totalSeconds = millis / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    class Factory(
        private val appContext: Context,
        private val streamRepository: StreamRepository,
        private val sponsorBlockRepository: SponsorBlockRepository,
        private val watchHistoryStore: WatchHistoryStore,
        private val userAffinityStore: UserAffinityStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PlayerViewModel(
                appContext,
                streamRepository,
                sponsorBlockRepository,
                watchHistoryStore,
                userAffinityStore
            ) as T
        }
    }

    private companion object {
        const val TAG = "PlayerViewModel"
        const val OVERLAY_IDLE_TIMEOUT_MS = 5_000L
        const val OVERLAY_BRIEF_TIMEOUT_MS = 3_000L
    }
}
