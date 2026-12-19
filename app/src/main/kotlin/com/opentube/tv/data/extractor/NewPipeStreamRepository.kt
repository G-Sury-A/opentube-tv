package com.opentube.tv.data.extractor

import android.util.Log
import com.opentube.tv.core.config.InnerTubeConfig
import com.opentube.tv.data.model.AudioTrackOption
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.model.VideoStreams
import com.opentube.tv.data.model.VideoTrackOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException

/**
 * Primary [StreamRepository] powered by NewPipeExtractor for signature deobfuscation,
 * feed/search extraction, and ad-free stream parsing, with [InnerTubeFallbackClient]
 * as a backup for playback extraction.
 */
class NewPipeStreamRepository(
    private val innerTubeFallback: InnerTubeFallbackClient
) : StreamRepository {

    override suspend fun getTrendingFeed(): StreamResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        try {
            val kioskExtractor = ServiceList.YouTube.kioskList.defaultKioskExtractor
            kioskExtractor.fetchPage()
            val items = kioskExtractor.initialPage.items
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toVideoItem() }

            if (items.isEmpty()) {
                StreamResult.Error(StreamError.ExtractionFailed("No trending videos returned."))
            } else {
                StreamResult.Success(items)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Trending feed extraction failed", t)
            StreamResult.Error(mapThrowableToError(t))
        }
    }

    override suspend fun search(query: String): StreamResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return@withContext getTrendingFeed()
        }

        try {
            val searchExtractor = ServiceList.YouTube.getSearchExtractor(cleanQuery)
            searchExtractor.fetchPage()
            val items = searchExtractor.initialPage.items
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toVideoItem() }

            StreamResult.Success(items)
        } catch (t: Throwable) {
            Log.e(TAG, "Search extraction failed for query=$cleanQuery", t)
            StreamResult.Error(mapThrowableToError(t))
        }
    }

    override suspend fun getFallbackStreams(videoId: String): StreamResult<VideoStreams> =
        innerTubeFallback.fetchStreams(videoId)

    override suspend fun getStreams(videoId: String): StreamResult<VideoStreams> = withContext(Dispatchers.IO) {
        val watchUrl = "${InnerTubeConfig.YOUTUBE_BASE_URL}/watch?v=$videoId"
        try {
            val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)

            val videoOnlyTracks = info.videoOnlyStreams.mapNotNull { stream ->
                val url = stream.content
                if (!AdStreamFilter.isCleanStreamUrl(url, stream.isUrl)) return@mapNotNull null
                if (stream.height <= 0) return@mapNotNull null
                VideoTrackOption(
                    url = url,
                    height = stream.height,
                    fps = stream.fps.coerceAtLeast(24),
                    codec = stream.codec.orEmpty(),
                    mimeType = stream.format?.mimeType.orEmpty(),
                    bitrate = stream.bitrate,
                    isVideoOnly = true
                )
            }

            val audioTracks = info.audioStreams.mapNotNull { stream ->
                val url = stream.content
                if (!AdStreamFilter.isCleanStreamUrl(url, stream.isUrl)) return@mapNotNull null
                AudioTrackOption(
                    url = url,
                    codec = stream.codec.orEmpty(),
                    mimeType = stream.format?.mimeType.orEmpty(),
                    averageBitrate = stream.averageBitrate
                )
            }

            val muxedTracks = info.videoStreams.mapNotNull { stream ->
                val url = stream.content
                if (!AdStreamFilter.isCleanStreamUrl(url, stream.isUrl)) return@mapNotNull null
                if (stream.height <= 0) return@mapNotNull null
                VideoTrackOption(
                    url = url,
                    height = stream.height,
                    fps = stream.fps.coerceAtLeast(24),
                    codec = stream.codec.orEmpty(),
                    mimeType = stream.format?.mimeType.orEmpty(),
                    bitrate = stream.bitrate,
                    isVideoOnly = false
                )
            }

            val hlsUrl = info.hlsUrl?.takeIf { AdStreamFilter.isCleanStreamUrl(it) }
            val isLive = info.streamType == StreamType.LIVE_STREAM ||
                info.streamType == StreamType.AUDIO_LIVE_STREAM

            Log.d(
                TAG,
                "Extracted streams for $videoId: videoOnly=${videoOnlyTracks.size}, audio=${audioTracks.size}, muxed=${muxedTracks.size}, hasHls=${hlsUrl != null}"
            )

            if (videoOnlyTracks.isNotEmpty() || muxedTracks.isNotEmpty() || hlsUrl != null) {
                return@withContext StreamResult.Success(
                    VideoStreams(
                        videoId = videoId,
                        title = info.name.orEmpty(),
                        channelName = info.uploaderName.orEmpty(),
                        durationSeconds = info.duration,
                        isLive = isLive,
                        videoOnlyTracks = videoOnlyTracks,
                        audioTracks = audioTracks,
                        muxedTracks = muxedTracks,
                        hlsUrl = hlsUrl
                    )
                )
            }

            Log.w(TAG, "NewPipe returned empty streams for $videoId, trying InnerTube fallback")
            innerTubeFallback.fetchStreams(videoId)
        } catch (t: Throwable) {
            Log.w(TAG, "NewPipe stream extraction failed for $videoId, trying InnerTube fallback", t)
            val fallbackResult = innerTubeFallback.fetchStreams(videoId)
            if (fallbackResult is StreamResult.Success) {
                fallbackResult
            } else {
                StreamResult.Error(mapThrowableToError(t))
            }
        }
    }

    private fun StreamInfoItem.toVideoItem(): VideoItem? {
        val id = AdStreamFilter.extractVideoId(url)
        if (id.isBlank()) return null
        val bestThumbnail = thumbnails
            .sortedByDescending { it.width }
            .firstOrNull { it.url.isNotBlank() }
            ?.url
            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"

        return VideoItem(
            id = id,
            title = name.orEmpty(),
            channelName = uploaderName.orEmpty(),
            thumbnailUrl = bestThumbnail,
            durationSeconds = duration,
            viewCount = viewCount,
            publishedText = textualUploadDate.orEmpty(),
            isLive = streamType == StreamType.LIVE_STREAM ||
                streamType == StreamType.AUDIO_LIVE_STREAM
        )
    }

    private fun mapThrowableToError(t: Throwable): StreamError {
        val msg = t.message.orEmpty()
        return when {
            t is ReCaptchaException ||
                msg.contains("403") ||
                msg.contains("429") ||
                msg.contains("Sign in", ignoreCase = true) ||
                msg.contains("bot", ignoreCase = true) -> {
                StreamError.Http403RateLimited()
            }
            t is IOException -> StreamError.NetworkUnavailable()
            else -> StreamError.ExtractionFailed(
                msg.ifBlank { "Unable to extract video streams." }
            )
        }
    }

    private companion object {
        const val TAG = "NewPipeStreamRepo"
    }
}
