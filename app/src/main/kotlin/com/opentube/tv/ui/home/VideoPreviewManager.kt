package com.opentube.tv.ui.home

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.opentube.tv.core.config.InnerTubeConfig
import com.opentube.tv.data.extractor.StreamRepository
import com.opentube.tv.data.extractor.StreamResult
import com.opentube.tv.data.model.SelectedPlaybackSource
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.model.VideoStreams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class VideoPreviewState(
    val activeVideoId: String? = null,
    val isReady: Boolean = false
)

/**
 * Single lightweight, muted ExoPlayer for inline TV card video previews.
 * Uses tiny buffers and prefers 360p/480p H.264/VP9 video-only tracks so previews
 * stay smooth even on low-RAM Android TV devices, and fails silently back to the thumbnail.
 */
@OptIn(UnstableApi::class)
class VideoPreviewManager(
    appContext: Context,
    private val streamRepository: StreamRepository,
    private val scope: CoroutineScope
) {
    private val context = appContext.applicationContext

    private val _state = MutableStateFlow(VideoPreviewState())
    val state: StateFlow<VideoPreviewState> = _state.asStateFlow()

    private var _exoPlayer: ExoPlayer? = null
    val exoPlayer: ExoPlayer? get() = _exoPlayer

    private var previewJob: Job? = null
    private var triedHlsFallback = false
    private var currentStreams: VideoStreams? = null

    private val streamsCache = object : LinkedHashMap<String, VideoStreams>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoStreams>?): Boolean {
            return size > 16
        }
    }

    private val httpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(InnerTubeConfig.DEFAULT_USER_AGENT)
        .setDefaultRequestProperties(InnerTubeConfig.streamPlaybackHeaders())
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(10_000)
        .setAllowCrossProtocolRedirects(true)

    private val mobileHttpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(InnerTubeConfig.INNERTUBE_USER_AGENT)
        .setDefaultRequestProperties(InnerTubeConfig.mobilePlaybackHeaders())
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(10_000)
        .setAllowCrossProtocolRedirects(true)

    private val playerListener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            val activeId = _state.value.activeVideoId
            if (!activeId.isNullOrBlank()) {
                _state.value = VideoPreviewState(activeVideoId = activeId, isReady = true)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val hlsFallback = currentStreams?.hlsUrl
            if (!triedHlsFallback && !hlsFallback.isNullOrBlank()) {
                triedHlsFallback = true
                playHlsSilently(hlsFallback)
                return
            }
            Log.d(TAG, "Preview skipped silently: ${error.errorCodeName}")
            stop()
        }
    }

    fun onVideoFocused(video: VideoItem) {
        if (video.isLive || video.id.isBlank()) {
            stop()
            return
        }
        if (_state.value.activeVideoId == video.id) return

        stop()
        previewJob = scope.launch {
            // Debounce so fast D-pad scrolling never wastes bandwidth or decoders.
            delay(FOCUS_DEBOUNCE_MS)

            val streams = streamsCache[video.id] ?: when (val res = streamRepository.getStreams(video.id)) {
                is StreamResult.Success -> res.data.also { streamsCache[video.id] = it }
                is StreamResult.Error -> {
                    Log.d(TAG, "Preview extraction failed for ${video.id}")
                    return@launch
                }
            }

            val selection = streams.selectPreviewSource() ?: return@launch
            val player = ensurePlayer()
            currentStreams = streams
            triedHlsFallback = selection is SelectedPlaybackSource.Hls
            _state.value = VideoPreviewState(activeVideoId = video.id, isReady = false)

            val mediaSource = when (selection) {
                is SelectedPlaybackSource.ProgressiveMuxed -> {
                    ProgressiveMediaSource.Factory(httpDataSourceFactory)
                        .createMediaSource(MediaItem.fromUri(Uri.parse(selection.stream.url)))
                }
                is SelectedPlaybackSource.Hls -> {
                    HlsMediaSource.Factory(mobileHttpDataSourceFactory)
                        .createMediaSource(MediaItem.fromUri(Uri.parse(selection.hlsUrl)))
                }
                is SelectedPlaybackSource.MergedAdaptive -> {
                    ProgressiveMediaSource.Factory(httpDataSourceFactory)
                        .createMediaSource(MediaItem.fromUri(Uri.parse(selection.video.url)))
                }
            }

            player.setMediaSource(mediaSource)
            player.prepare()
            player.playWhenReady = true
        }
    }

    fun stop() {
        previewJob?.cancel()
        previewJob = null
        currentStreams = null
        triedHlsFallback = false
        _exoPlayer?.let { player ->
            player.stop()
            player.clearMediaItems()
        }
        if (_state.value.activeVideoId != null || _state.value.isReady) {
            _state.value = VideoPreviewState()
        }
    }

    fun release() {
        stop()
        _exoPlayer?.let { player ->
            player.removeListener(playerListener)
            player.release()
        }
        _exoPlayer = null
    }

    private fun playHlsSilently(hlsUrl: String) {
        val player = _exoPlayer ?: return
        val source = HlsMediaSource.Factory(mobileHttpDataSourceFactory)
            .createMediaSource(MediaItem.fromUri(Uri.parse(hlsUrl)))
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
    }

    private fun ensurePlayer(): ExoPlayer {
        _exoPlayer?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_000,
                /* maxBufferMs = */ 6_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
            )
            .build()
        return ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                addListener(playerListener)
            }
            .also { _exoPlayer = it }
    }

    private companion object {
        const val TAG = "VideoPreviewMgr"
        const val FOCUS_DEBOUNCE_MS = 1_100L
    }
}
