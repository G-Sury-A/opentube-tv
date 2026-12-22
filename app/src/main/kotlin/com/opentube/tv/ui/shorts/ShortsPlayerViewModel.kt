package com.opentube.tv.ui.shorts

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
import com.opentube.tv.data.model.QualityOption
import com.opentube.tv.data.model.SelectedPlaybackSource
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.model.VideoStreams
import com.opentube.tv.data.ranking.RecommendationEngine
import com.opentube.tv.data.shorts.ShortsQueueHolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ShortsUiState(
    val currentShort: VideoItem? = null,
    val isLoadingStreams: Boolean = true,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val isLoadingMore: Boolean = false,
    val activeStreamBadge: String = "",
    val statusToast: String? = null,
    val errorMessage: String? = null,
    val isRateLimitedError: Boolean = false
)

@OptIn(UnstableApi::class)
class ShortsPlayerViewModel(
    appContext: Context,
    private val streamRepository: StreamRepository,
    private val userAffinityStore: UserAffinityStore,
    private val shortsQueueHolder: ShortsQueueHolder
) : ViewModel() {

    val queue: StateFlow<List<VideoItem>> = shortsQueueHolder.items

    private val _uiState = MutableStateFlow(ShortsUiState())
    val uiState: StateFlow<ShortsUiState> = _uiState.asStateFlow()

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
        .setBufferDurationsMs(8_000, 25_000, 1_000, 2_000)
        .build()

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext.applicationContext)
        .setLoadControl(loadControl)
        .setAudioAttributes(audioAttributes, true)
        .setHandleAudioBecomingNoisy(true)
        .build()
        .apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }

    // Small in-memory stream cache so scrolling back up feels instantaneous.
    private val streamsCache = object : LinkedHashMap<String, VideoStreams>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoStreams>?): Boolean {
            return size > 6
        }
    }

    private var activeVideoId: String? = null
    private var activeVideoStartMs: Long = 0L
    private var fallbackStage = 0
    private var fetchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var toastJob: Job? = null
    private var seedCursor = 0
    private var isReleased = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _uiState.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "Shorts playback error (stage=$fallbackStage): ${error.errorCodeName}", error)
            val isHttp403 = error.cause?.message?.contains("403") == true ||
                error.message?.contains("403") == true
            if (isHttp403 && tryFallback()) return

            _uiState.update {
                it.copy(
                    isLoadingStreams = false,
                    isBuffering = false,
                    errorMessage = if (isHttp403) {
                        "HTTP 403 on this Short. Scroll down for the next Short or retry."
                    } else {
                        "Could not play this Short: ${error.localizedMessage ?: error.errorCodeName}"
                    },
                    isRateLimitedError = isHttp403
                )
            }
        }
    }

    init {
        exoPlayer.addListener(playerListener)
    }

    fun playShort(short: VideoItem, currentIndex: Int) {
        if (short.id == activeVideoId && _uiState.value.errorMessage == null) {
            maybeLoadMore(currentIndex)
            return
        }

        recordActiveShortAffinity()

        activeVideoId = short.id
        activeVideoStartMs = System.currentTimeMillis()
        // Immediately record this Short as viewed so scrolling ahead never re-suggests it.
        userAffinityStore.markShortViewed(short.id)
        fallbackStage = 0
        fetchJob?.cancel()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()

        _uiState.update {
            it.copy(
                currentShort = short,
                isLoadingStreams = true,
                isBuffering = true,
                errorMessage = null,
                isRateLimitedError = false,
                activeStreamBadge = ""
            )
        }

        maybeLoadMore(currentIndex)

        val cached = streamsCache[short.id]
        if (cached != null) {
            prepareStreams(cached, useMobileFactory = false)
            return
        }

        fetchJob = viewModelScope.launch {
            when (val res = streamRepository.getStreams(short.id)) {
                is StreamResult.Success -> {
                    if (isReleased || activeVideoId != short.id) return@launch
                    streamsCache[short.id] = res.data
                    prepareStreams(res.data, useMobileFactory = false)
                }
                is StreamResult.Error -> {
                    if (isReleased || activeVideoId != short.id) return@launch
                    _uiState.update {
                        it.copy(
                            isLoadingStreams = false,
                            isBuffering = false,
                            errorMessage = res.error.message,
                            isRateLimitedError = res.error is StreamError.Http403RateLimited
                        )
                    }
                }
            }
        }
    }

    fun retryCurrent() {
        val current = _uiState.value.currentShort ?: return
        streamsCache.remove(current.id)
        activeVideoId = null
        val index = queue.value.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
        playShort(current, index)
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
            showToast("Paused")
        } else {
            exoPlayer.play()
            showToast("Playing")
        }
    }

    fun seekBy(deltaMs: Long) {
        val dur = exoPlayer.duration.takeIf { it > 0L } ?: 0L
        val target = if (dur > 0L) {
            (exoPlayer.currentPosition + deltaMs).coerceIn(0L, dur)
        } else {
            (exoPlayer.currentPosition + deltaMs).coerceAtLeast(0L)
        }
        exoPlayer.seekTo(target)
        val secs = deltaMs / 1000L
        showToast(if (secs >= 0) "+${secs}s" else "${secs}s")
    }

    fun releasePlayer() {
        if (isReleased) return
        recordActiveShortAffinity()
        isReleased = true
        fetchJob?.cancel()
        loadMoreJob?.cancel()
        toastJob?.cancel()
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
    }

    override fun onCleared() {
        super.onCleared()
        releasePlayer()
    }

    private fun tryFallback(): Boolean {
        val currentId = activeVideoId ?: return false
        val currentStreams = streamsCache[currentId]
        val hlsUrl = currentStreams?.hlsUrl
        if (fallbackStage == 0 && !hlsUrl.isNullOrBlank()) {
            fallbackStage = 1
            val source = HlsMediaSource.Factory(mobileHttpDataSourceFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(hlsUrl)))
            exoPlayer.setMediaSource(source)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            _uiState.update { it.copy(activeStreamBadge = "HLS", errorMessage = null) }
            return true
        }
        if (fallbackStage <= 1) {
            fallbackStage = 2
            fetchJob?.cancel()
            fetchJob = viewModelScope.launch {
                when (val res = streamRepository.getFallbackStreams(currentId)) {
                    is StreamResult.Success -> {
                        if (isReleased || activeVideoId != currentId) return@launch
                        streamsCache[currentId] = res.data
                        prepareStreams(res.data, useMobileFactory = true)
                    }
                    is StreamResult.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoadingStreams = false,
                                isBuffering = false,
                                errorMessage = res.error.message,
                                isRateLimitedError = res.error is StreamError.Http403RateLimited
                            )
                        }
                    }
                }
            }
            return true
        }
        return false
    }

    private fun prepareStreams(streams: VideoStreams, useMobileFactory: Boolean) {
        val selection = streams.selectSource(QualityOption.AUTO, maxAutoHeight = maxAutoHeight)
        if (selection == null) {
            _uiState.update {
                it.copy(
                    isLoadingStreams = false,
                    isBuffering = false,
                    errorMessage = "No playable ad-free stream found for this Short."
                )
            }
            return
        }
        val factory = if (useMobileFactory) mobileHttpDataSourceFactory else httpDataSourceFactory
        val mediaSource: MediaSource
        val badge: String

        when (selection) {
            is SelectedPlaybackSource.MergedAdaptive -> {
                val v = ProgressiveMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.video.url)))
                val a = ProgressiveMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.audio.url)))
                mediaSource = MergingMediaSource(v, a)
                badge = "${selection.video.height}p"
            }
            is SelectedPlaybackSource.ProgressiveMuxed -> {
                mediaSource = ProgressiveMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.stream.url)))
                badge = "${selection.stream.height}p"
            }
            is SelectedPlaybackSource.Hls -> {
                mediaSource = HlsMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(selection.hlsUrl)))
                badge = "HLS"
            }
        }

        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        _uiState.update {
            it.copy(
                isLoadingStreams = false,
                activeStreamBadge = badge,
                errorMessage = null,
                isRateLimitedError = false
            )
        }
    }

    private fun maybeLoadMore(currentIndex: Int) {
        val currentSize = queue.value.size
        if (loadMoreJob?.isActive == true || currentIndex < currentSize - 3) return

        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val snapshot = userAffinityStore.snapshot.value
            val seeds = RecommendationEngine.buildShortsSeeds(snapshot)
            if (seeds.isNotEmpty()) {
                val batch = mutableListOf<VideoItem>()
                repeat(2) {
                    val seed = seeds[seedCursor % seeds.size]
                    seedCursor++
                    when (val res = streamRepository.getShortsForSeed(seed, pageToken = null)) {
                        is StreamResult.Success -> batch.addAll(res.data.items)
                        is StreamResult.Error -> Unit
                    }
                }
                val excludedIds = userAffinityStore.snapshot.value.viewedShortIds
                val ranked = RecommendationEngine.rankAndInterleaveShorts(
                    candidates = batch,
                    snapshot = snapshot,
                    watchedIds = excludedIds,
                    excludeWatched = true
                )
                shortsQueueHolder.appendShorts(ranked, excludedIds = excludedIds)
            }
            _uiState.update { it.copy(isLoadingMore = false) }
        }
    }

    private fun recordActiveShortAffinity() {
        val short = _uiState.value.currentShort ?: return
        if (activeVideoStartMs <= 0L) return
        val elapsedMs = (System.currentTimeMillis() - activeVideoStartMs).coerceAtLeast(0L)
        if (elapsedMs < 1_500L) return
        val durMs = exoPlayer.duration.takeIf { it > 0L } ?: (short.durationSeconds * 1000L)
        userAffinityStore.recordShortWatch(
            videoId = short.id,
            channelName = short.channelName,
            title = short.title,
            watchDurationMs = elapsedMs,
            durationMs = durMs
        )
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(statusToast = message) }
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(1_200L)
            _uiState.update { it.copy(statusToast = null) }
        }
    }

    class Factory(
        private val appContext: Context,
        private val streamRepository: StreamRepository,
        private val userAffinityStore: UserAffinityStore,
        private val shortsQueueHolder: ShortsQueueHolder
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ShortsPlayerViewModel(
                appContext,
                streamRepository,
                userAffinityStore,
                shortsQueueHolder
            ) as T
        }
    }

    private companion object {
        const val TAG = "ShortsPlayerVM"
    }
}
